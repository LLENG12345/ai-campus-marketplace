package com.example.marketplace_backend.product;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import com.example.marketplace_backend.admin.AdminLogService;
import com.example.marketplace_backend.auth.*;
import com.example.marketplace_backend.category.*;
import com.example.marketplace_backend.common.*;
import com.example.marketplace_backend.file.*;
import com.example.marketplace_backend.user.*;
import jakarta.validation.constraints.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ProductService {
    private final ProductRepository products;private final ProductImageRepository images;
    private final CategoryRepository categories;private final UserRepository users;
    private final CurrentUser current;private final FileService files;private final AdminLogService logs;
    public ProductService(ProductRepository products,ProductImageRepository images,CategoryRepository categories,
                          UserRepository users,CurrentUser current,FileService files,AdminLogService logs){
        this.products=products;this.images=images;this.categories=categories;this.users=users;this.current=current;this.files=files;this.logs=logs;
    }
    public record Input(@NotBlank @Size(max=100) String title,@NotBlank @Size(max=5000) String description,
                        @NotNull @Positive Long categoryId,
                        @NotNull @DecimalMin("0.00") @DecimalMax("99999999.99") @Digits(integer=8,fraction=2) BigDecimal price,
                        @DecimalMin("0.00") @DecimalMax("99999999.99") @Digits(integer=8,fraction=2) BigDecimal originalPrice,
                        @NotNull Product.Condition condition,@NotBlank @Size(max=100) String location,
                        @NotNull @Size(max=9) List<@NotNull @Positive Long> imageIds){}
    public record Reason(@NotBlank @Size(max=255) String reason){}
    public record Image(Long id,String url){}
    public record Seller(Long id,String nickname,String avatarUrl){}
    public record View(Long id,String title,String description,Long categoryId,String categoryName,boolean categoryEnabled,
                       BigDecimal price,BigDecimal originalPrice,Product.Condition condition,String location,Product.Status status,
                       Seller seller,List<Image> images,boolean deleted,Instant createdAt,Instant updatedAt){}

    @Transactional(readOnly=true)
    public PageResponse<View> list(Long categoryId,Product.Status status,int page,int size,String scope){
        Specification<Product> spec=(r,q,b)->b.isFalse(r.get("deleted"));
        if("mine".equals(scope))spec=spec.and((r,q,b)->b.equal(r.get("sellerId"),current.id()));
        else if(!"admin".equals(scope)){
            spec=spec.and((r,q,b)->{
                var seller=q.subquery(Long.class);var u=seller.from(User.class);
                seller.select(u.get("id")).where(b.equal(u.get("id"),r.get("sellerId")),b.isTrue(u.get("enabled")));
                return b.and(b.equal(r.get("status"),Product.Status.ON_SALE),b.exists(seller));
            });
        }
        if(categoryId!=null)spec=spec.and((r,q,b)->b.equal(r.get("categoryId"),categoryId));
        if(status!=null&&!"public".equals(scope))spec=spec.and((r,q,b)->b.equal(r.get("status"),status));
        return PageResponse.from(products.findAll(spec,PageResponse.request(page,size)).map(this::view));
    }
    @Transactional(readOnly=true) public View detail(Long id){
        Product p=products.findById(id).filter(v->!v.deleted).orElseThrow(()->missing());
        var auth=SecurityContextHolder.getContext().getAuthentication();
        boolean privileged=auth!=null&&auth.getPrincipal() instanceof PlatformUser
                &&(current.id().equals(p.sellerId)||current.get().getRole()==User.Role.ADMIN);
        if(!privileged&&(p.status!=Product.Status.ON_SALE||!users.findById(p.sellerId).map(User::isEnabled).orElse(false)))throw missing();
        return view(p);
    }
    @Transactional public View create(Input input){
        Product p=new Product();p.sellerId=current.id();apply(p,input,true);products.saveAndFlush(p);
        replaceImages(p,input.imageIds());return view(p);
    }
    @Transactional public View edit(Long id,Input input){
        Product p=ownedLocked(id);requireEditable(p);apply(p,input,false);replaceImages(p,input.imageIds());products.flush();return view(p);
    }
    @Transactional public View action(Long id,String action){
        Product p=ownedLocked(id);
        switch(action){
            case "publish" -> {
                if(p.status!=Product.Status.DRAFT&&p.status!=Product.Status.OFF_SHELF)throw conflict("当前状态不能上架");
                activeCategory(p.categoryId);
                if(images.findByProductIdOrderBySortOrderAsc(id).isEmpty())throw conflict("请至少添加一张商品图片再上架");
                p.status=Product.Status.ON_SALE;
            }
            case "off-shelf" -> {if(p.status!=Product.Status.ON_SALE)throw conflict("仅已上架商品可以下架");p.status=Product.Status.OFF_SHELF;}
            case "delete" -> {requireEditable(p);p.deleted=true;}
            default -> throw new BusinessException(HttpStatus.BAD_REQUEST,"未知商品操作");
        }
        products.flush();return view(p);
    }
    @Transactional public View block(Long id,String reason){
        Product p=locked(id);
        if(p.status==Product.Status.BLOCKED||p.status==Product.Status.SOLD)throw conflict("当前商品不能违规下架");
        if(p.status==Product.Status.RESERVED)throw conflict("交易中商品需要交易模块协调处置，当前不支持直接下架");
        p.status=Product.Status.BLOCKED;logs.record("BLOCK_PRODUCT","PRODUCT",id,reason);products.flush();return view(p);
    }
    // Round 3: call within the trade transaction after authenticating the buyer/seller.
    // Never expose these transitions through a client-supplied status field.
    @Transactional(propagation=Propagation.MANDATORY) public Product lockForTrade(Long id){return locked(id);}
    @Transactional(propagation=Propagation.MANDATORY) public void reserveForTrade(Long id){Product p=locked(id);if(p.status!=Product.Status.ON_SALE)throw conflict("商品不可交易");p.status=Product.Status.RESERVED;}
    @Transactional(propagation=Propagation.MANDATORY) public void completeForTrade(Long id){Product p=locked(id);if(p.status!=Product.Status.RESERVED)throw conflict("商品不在交易中");p.status=Product.Status.SOLD;}
    @Transactional(propagation=Propagation.MANDATORY) public void releaseForTrade(Long id){Product p=locked(id);if(p.status==Product.Status.BLOCKED)return;if(p.status!=Product.Status.RESERVED)throw conflict("商品不在交易中");p.status=Product.Status.ON_SALE;}
    private void apply(Product p,Input i,boolean creating){
        Category c=categories.lock(i.categoryId()).orElseThrow(()->new BusinessException(HttpStatus.BAD_REQUEST,"分类不存在"));
        if(!c.enabled&&(creating||!i.categoryId().equals(p.categoryId)))throw conflict("分类已停用，请选择其他分类");
        p.title=i.title().trim();p.description=i.description().trim();p.categoryId=i.categoryId();p.price=i.price();p.originalPrice=i.originalPrice();p.condition=i.condition();p.location=i.location().trim();
    }
    private void replaceImages(Product p,List<Long> ids){
        if(new HashSet<>(ids).size()!=ids.size())throw new BusinessException(HttpStatus.BAD_REQUEST,"商品图片不能重复");
        if(p.status==Product.Status.ON_SALE&&ids.isEmpty())throw conflict("已上架商品须保留至少一张图片");
        // Consistent file lock order prevents two edits deadlocking on shared uploads.
        for(Long id:ids.stream().sorted().toList()){
            files.requireOwned(id);
            if(users.existsByAvatarFileId(id))throw conflict("头像图片不能同时用作商品图片");
            var image=images.findByFileId(id);
            if(image.isPresent()&&!image.get().productId.equals(p.id))throw conflict("图片已经用于其他商品");
        }
        images.deleteByProductId(p.id);images.flush();
        for(int i=0;i<ids.size();i++)images.save(new ProductImage(p.id,ids.get(i),i));images.flush();
    }
    private Product ownedLocked(Long id){Product p=locked(id);if(!p.sellerId.equals(current.id()))throw new BusinessException(HttpStatus.FORBIDDEN,"只能管理自己发布的商品");return p;}
    private Product locked(Long id){return products.lock(id).filter(v->!v.deleted).orElseThrow(()->missing());}
    private void requireEditable(Product p){if(!Set.of(Product.Status.DRAFT,Product.Status.ON_SALE,Product.Status.OFF_SHELF).contains(p.status))throw conflict("交易中、已售出或违规商品不能编辑或删除");}
    private void activeCategory(Long id){if(!categories.lock(id).map(c->c.enabled).orElse(false))throw conflict("分类已停用，请修改分类后上架");}
    private View view(Product p){
        var category=categories.findById(p.categoryId).orElseThrow();var seller=users.findById(p.sellerId).orElseThrow();
        return new View(p.id,p.title,p.description,p.categoryId,category.name,category.enabled,p.price,p.originalPrice,p.condition,p.location,p.status,
                new Seller(seller.getId(),seller.getNickname(),seller.getAvatarFileId()==null?null:"/api/files/"+seller.getAvatarFileId()),
                images.findByProductIdOrderBySortOrderAsc(p.id).stream().map(i->new Image(i.fileId,"/api/files/"+i.fileId)).toList(),p.deleted,p.createdAt,p.updatedAt);
    }
    private static BusinessException missing(){return new BusinessException(HttpStatus.NOT_FOUND,"商品不存在或暂不可见");}
    private static BusinessException conflict(String message){return new BusinessException(HttpStatus.CONFLICT,message);}
}
