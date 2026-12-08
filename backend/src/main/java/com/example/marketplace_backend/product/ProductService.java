package com.example.marketplace_backend.product;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import com.example.marketplace_backend.admin.AdminLogService;
import com.example.marketplace_backend.auth.*;
import com.example.marketplace_backend.category.*;
import com.example.marketplace_backend.common.*;
import com.example.marketplace_backend.favorite.FavoriteRepository;
import com.example.marketplace_backend.file.*;
import com.example.marketplace_backend.notification.Notification;
import com.example.marketplace_backend.notification.NotificationService;
import com.example.marketplace_backend.trade.*;
import com.example.marketplace_backend.user.*;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ProductService {
    private static final List<Trade.Status> BUYER_READABLE_TRADES = List.of(Trade.Status.ACCEPTED, Trade.Status.COMPLETED);
    private final ProductRepository products;
    private final ProductImageRepository images;
    private final CategoryRepository categories;
    private final UserRepository users;
    private final CurrentUser current;
    private final FileService files;
    private final AdminLogService logs;
    private final FavoriteRepository favorites;
    private final TradeLifecycleService tradeLifecycle;
    private final TradeRepository trades;
    private final NotificationService notifications;
    private final EntityManager entityManager;

    public ProductService(ProductRepository products, ProductImageRepository images, CategoryRepository categories,
                          UserRepository users, CurrentUser current, FileService files, AdminLogService logs,
                          FavoriteRepository favorites, TradeLifecycleService tradeLifecycle,
                          TradeRepository trades, NotificationService notifications, EntityManager entityManager) {
        this.products = products;
        this.images = images;
        this.categories = categories;
        this.users = users;
        this.current = current;
        this.files = files;
        this.logs = logs;
        this.favorites = favorites;
        this.tradeLifecycle = tradeLifecycle;
        this.trades = trades;
        this.notifications = notifications;
        this.entityManager = entityManager;
    }

    public record Input(@NotBlank @Size(max = 100) String title, @NotBlank @Size(max = 5000) String description,
                        @NotNull @Positive Long categoryId,
                        @NotNull @DecimalMin("0.00") @DecimalMax("99999999.99") @Digits(integer = 8, fraction = 2) BigDecimal price,
                        @DecimalMin("0.00") @DecimalMax("99999999.99") @Digits(integer = 8, fraction = 2) BigDecimal originalPrice,
                        @NotNull Product.Condition condition, @NotBlank @Size(max = 100) String location,
                        @NotNull @Size(max = 9) List<@NotNull @Positive Long> imageIds) {}

    public record Reason(@NotBlank @Size(max = 255) String reason) {}
    public record Image(Long id, String url) {}
    public record Seller(Long id, String nickname, String avatarUrl) {}
    public record View(Long id, String title, String description, Long categoryId, String categoryName, boolean categoryEnabled,
                       BigDecimal price, BigDecimal originalPrice, Product.Condition condition, String location, Product.Status status,
                       Seller seller, List<Image> images, boolean deleted, Instant createdAt, Instant updatedAt, boolean favorited) {}

    @Transactional(readOnly = true)
    public PageResponse<View> list(Long categoryId, Product.Status status, int page, int size, String scope) {
        if ("public".equals(scope)) return search(new ProductSearch(null, categoryId, null, null, null, null), page, size);
        Specification<Product> spec = (r, q, b) -> b.isFalse(r.get("deleted"));
        if ("mine".equals(scope)) spec = spec.and((r, q, b) -> b.equal(r.get("sellerId"), current.id()));
        else if (!"admin".equals(scope)) throw new BusinessException(HttpStatus.BAD_REQUEST, "未知商品查询范围");
        if (categoryId != null) spec = spec.and((r, q, b) -> b.equal(r.get("categoryId"), categoryId));
        if (status != null && !"public".equals(scope)) spec = spec.and((r, q, b) -> b.equal(r.get("status"), status));
        var result = products.findAll(spec, PageResponse.request(page, size));
        return new PageResponse<>(views(result.getContent()), result.getTotalElements(), page, size);
    }

    @Transactional(readOnly = true)
    public PageResponse<View> search(ProductSearch search, int page, int size) {
        var result = products.findAll(search.specification(), search.pageable(page, size));
        return new PageResponse<>(views(result.getContent()), result.getTotalElements(), page, size);
    }

    /** Favorites never confer detail or file access, even for the owner or an administrator. */
    public record FavoritePreview(String availability, boolean detailAccessible, View product) {}

    @Transactional(readOnly = true)
    public Map<Long, FavoritePreview> favoritePreviews(Collection<Long> ids) {
        var result = new HashMap<Long, FavoritePreview>();
        if (ids.isEmpty()) return result;
        var page = products.findAllById(ids);
        var sellers = new HashMap<Long, User>();
        users.findAllById(page.stream().map(p -> p.sellerId).distinct().toList()).forEach(u -> sellers.put(u.getId(), u));
        var visible = page.stream().filter(p -> !p.deleted && sellers.containsKey(p.sellerId) && sellers.get(p.sellerId).isEnabled()
                && Set.of(Product.Status.ON_SALE, Product.Status.OFF_SHELF, Product.Status.RESERVED, Product.Status.SOLD).contains(p.status)).toList();
        // Only load images for public products. Hidden pictures are neither returned nor fetched for favorites.
        var publicIds = visible.stream().filter(p -> p.status == Product.Status.ON_SALE).map(p -> p.id).toList();
        var categoriesById = new HashMap<Long, Category>();
        categories.findAllById(visible.stream().map(p -> p.categoryId).distinct().toList()).forEach(c -> categoriesById.put(c.id, c));
        var pictures = imageGroups(publicIds);
        for (Product p : visible) {
            boolean open = p.status == Product.Status.ON_SALE;
            View v = view(p, categoriesById.get(p.categoryId), sellers.get(p.sellerId), pictures.getOrDefault(p.id, List.of()), true);
            if (!open) {
                v = new View(v.id(), v.title(), "", v.categoryId(), v.categoryName(), v.categoryEnabled(), v.price(), null,
                        v.condition(), "", v.status(), new Seller(v.seller().id(), v.seller().nickname(), null),
                        List.of(), false, v.createdAt(), v.updatedAt(), true);
            }
            result.put(p.id, new FavoritePreview(p.status.name(), open, v));
        }
        return result;
    }

    // Acquire shared product lock then ascending user locks so different users favorite concurrently
    // without hot-row write contention while serializing duplicate requests from the same user.
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForFavorite(Long id, Long userId) {
        Product p = products.lockShared(id).orElseThrow(ProductService::missing);
        if (p.deleted || p.status != Product.Status.ON_SALE) throw missing();
        if (userId.equals(p.sellerId)) {
            User self = users.findForUpdate(userId).orElseThrow(ProductService::missing);
            if (!self.isEnabled()) throw missing();
        } else if (userId < p.sellerId) {
            users.findForUpdate(userId).orElseThrow(ProductService::missing);
            if (!users.findForShare(p.sellerId).map(User::isEnabled).orElse(false)) throw missing();
        } else {
            if (!users.findForShare(p.sellerId).map(User::isEnabled).orElse(false)) throw missing();
            users.findForUpdate(userId).orElseThrow(ProductService::missing);
        }
    }

    @Transactional(readOnly = true)
    public View detail(Long id) {
        Product p = products.findById(id).filter(v -> !v.deleted).orElseThrow(ProductService::missing);
        var auth = SecurityContextHolder.getContext().getAuthentication();
        PlatformUser principal = auth != null && auth.getPrincipal() instanceof PlatformUser u ? u : null;
        boolean privileged = principal != null
                && (principal.getId().equals(p.sellerId) || principal.getRole() == User.Role.ADMIN);
        if (!privileged) {
            boolean publiclyVisible = p.status == Product.Status.ON_SALE
                    && users.findById(p.sellerId).map(User::isEnabled).orElse(false);
            boolean tradeBuyer = !publiclyVisible && principal != null
                    && (p.status == Product.Status.RESERVED || p.status == Product.Status.SOLD)
                    && trades.existsByProductIdAndBuyerIdAndStatusIn(p.id, principal.getId(), BUYER_READABLE_TRADES);
            if (!publiclyVisible && !tradeBuyer) throw missing();
        }
        return view(p);
    }

    @Transactional
    public View create(Input input) {
        Product p = new Product();
        p.sellerId = current.id();
        apply(p, input, true);
        products.saveAndFlush(p);
        replaceImages(p, input.imageIds());
        return view(p);
    }

    @Transactional
    public View edit(Long id, Input input) {
        Product p = ownedLocked(id);
        requireEditable(p);
        apply(p, input, false);
        replaceImages(p, input.imageIds());
        // Force an optimistic version bump even when only scalar image rows changed within the same clock tick.
        p.updatedAt = Instant.now();
        entityManager.lock(p, LockModeType.OPTIMISTIC_FORCE_INCREMENT);
        products.flush();
        return view(p);
    }

    @Transactional
    public View action(Long id, String action) {
        Product p = ownedLocked(id);
        switch (action) {
            case "publish" -> {
                if (p.status != Product.Status.DRAFT && p.status != Product.Status.OFF_SHELF) {
                    throw conflict("当前状态不能上架");
                }
                activeCategory(p.categoryId);
                if (images.findByProductIdOrderBySortOrderAsc(id).isEmpty()) {
                    throw conflict("请至少添加一张商品图片再上架");
                }
                p.status = Product.Status.ON_SALE;
            }
            case "off-shelf" -> {
                if (p.status != Product.Status.ON_SALE) throw conflict("仅已上架商品可以下架");
                p.status = Product.Status.OFF_SHELF;
                tradeLifecycle.closePendingForSeller(id, "卖家主动下架商品，待处理申请已关闭；重新上架需重新申请");
            }
            case "delete" -> {
                requireEditable(p);
                images.deleteByProductId(p.id);
                images.flush();
                p.deleted = true;
                tradeLifecycle.closePendingForSeller(id, "卖家删除商品，待处理申请已关闭");
            }
            default -> throw new BusinessException(HttpStatus.BAD_REQUEST, "未知商品操作");
        }
        products.flush();
        return view(p);
    }

    @Transactional
    public View block(Long id, String reason) {
        if (current.get().getRole() != User.Role.ADMIN) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "仅管理员可以违规下架商品");
        }
        String normalizedReason = reason == null ? "" : reason.strip();
        if (normalizedReason.isEmpty() || normalizedReason.length() > 255) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "违规原因须为 1～255 字");
        }
        Product p = locked(id);
        if (p.status == Product.Status.BLOCKED || p.status == Product.Status.SOLD) {
            throw conflict("当前商品不能违规下架");
        }
        if (p.status == Product.Status.RESERVED && p.reservedTradeId == null) {
            throw conflict("预订商品缺少占用交易，请人工核查");
        }
        p.status = Product.Status.BLOCKED;
        tradeLifecycle.closeForBlockedProduct(p, normalizedReason);
        p.reservedTradeId = null;
        logs.record("BLOCK_PRODUCT", "PRODUCT", id, normalizedReason);
        notifications.publishAfterCommit(List.of(new Notification(
                p.sellerId, Notification.Type.SYSTEM, "商品被违规下架",
                "你的商品《" + p.title + "》因违规被下架：" + normalizedReason, "PRODUCT", p.id)));
        products.flush();
        return view(p);
    }

    // Round 3: call within the trade transaction after authenticating the buyer/seller.
    // Never expose these transitions through a client-supplied status field.
    @Transactional(propagation = Propagation.MANDATORY)
    public Product lockForTrade(Long id) {
        // A participant must still be able to cancel a pending application after soft deletion.
        return products.lock(id).orElseThrow(ProductService::missing);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void reserveForTrade(Long id, Long tradeId) {
        Product p = lockForTrade(id);
        if (p.deleted || p.status != Product.Status.ON_SALE || p.reservedTradeId != null) {
            throw conflict("商品不可交易");
        }
        p.status = Product.Status.RESERVED;
        p.reservedTradeId = tradeId;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void completeForTrade(Long id, Long tradeId) {
        Product p = lockForTrade(id);
        if (p.deleted || p.status != Product.Status.RESERVED || !tradeId.equals(p.reservedTradeId)) {
            throw conflict("商品已不由这笔交易占用");
        }
        p.status = Product.Status.SOLD;
        p.reservedTradeId = null;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void releaseForTrade(Long id, Long tradeId) {
        Product p = lockForTrade(id);
        if (p.reservedTradeId != null && !tradeId.equals(p.reservedTradeId)) {
            throw conflict("商品已由其他交易占用");
        }
        if (p.status == Product.Status.BLOCKED) {
            p.reservedTradeId = null;
            return;
        }
        if (p.status != Product.Status.RESERVED || !tradeId.equals(p.reservedTradeId)) {
            throw conflict("商品已不由这笔交易占用");
        }
        boolean publishable = !p.deleted
                && users.findForShare(p.sellerId).map(User::isEnabled).orElse(false)
                && categories.findForShare(p.categoryId).map(c -> c.enabled).orElse(false)
                && !images.findByProductIdOrderBySortOrderAsc(id).isEmpty();
        p.reservedTradeId = null;
        p.status = publishable ? Product.Status.ON_SALE : Product.Status.OFF_SHELF;
    }

    private void apply(Product p, Input i, boolean creating) {
        Category c = categories.lock(i.categoryId())
                .orElseThrow(() -> new BusinessException(HttpStatus.BAD_REQUEST, "分类不存在"));
        if (!c.enabled && (creating || !i.categoryId().equals(p.categoryId))) {
            throw conflict("分类已停用，请选择其他分类");
        }
        String title = i.title().strip();
        String description = i.description().strip();
        String location = i.location().strip();
        if (title.isEmpty() || description.isEmpty() || location.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "标题、描述与交接地点不能为空");
        }
        p.title = title;
        p.description = description;
        p.categoryId = i.categoryId();
        p.price = i.price();
        p.originalPrice = i.originalPrice();
        p.condition = i.condition();
        p.location = location;
    }

    private void replaceImages(Product p, List<Long> ids) {
        if (new HashSet<>(ids).size() != ids.size()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "商品图片不能重复");
        }
        if (p.status == Product.Status.ON_SALE && ids.isEmpty()) {
            throw conflict("已上架商品须保留至少一张图片");
        }
        // Acquire all file locks in deterministic order BEFORE any consistent snapshot read
        // so InnoDB REPEATABLE READ establishes its snapshot after all concurrent mutations commit.
        List<Long> sortedIds = ids.stream().sorted().toList();
        for (Long id : sortedIds) {
            files.requireOwned(id);
        }
        for (Long id : sortedIds) {
            if (users.existsByAvatarFileId(id)) throw conflict("头像图片不能同时用作商品图片");
            var image = images.findByFileId(id);
            if (image.isPresent() && !image.get().productId.equals(p.id)) {
                throw conflict("图片已经用于其他商品");
            }
        }
        images.deleteByProductId(p.id);
        images.flush();
        for (int i = 0; i < ids.size(); i++) {
            images.save(new ProductImage(p.id, ids.get(i), i));
        }
        images.flush();
    }

    private Product ownedLocked(Long id) {
        Product p = locked(id);
        if (!p.sellerId.equals(current.id())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "只能管理自己发布的商品");
        }
        return p;
    }

    private Product locked(Long id) {
        return products.lock(id).filter(v -> !v.deleted).orElseThrow(ProductService::missing);
    }

    private void requireEditable(Product p) {
        if (!Set.of(Product.Status.DRAFT, Product.Status.ON_SALE, Product.Status.OFF_SHELF).contains(p.status)) {
            throw conflict("交易中、已售出或违规商品不能编辑或删除");
        }
    }

    private void activeCategory(Long id) {
        if (!categories.lock(id).map(c -> c.enabled).orElse(false)) {
            throw conflict("分类已停用，请修改分类后上架");
        }
    }

    private View view(Product p) {
        var category = categories.findById(p.categoryId).orElseThrow();
        var seller = users.findById(p.sellerId).orElseThrow();
        return view(p, category, seller, images.findByProductIdOrderBySortOrderAsc(p.id),
                favoriteIds(List.of(p.id)).contains(p.id));
    }

    // Page products first, then use bounded IN queries. Never collection-fetch-join a pageable query.
    private List<View> views(List<Product> page) {
        if (page.isEmpty()) return List.of();
        var categoryMap = new HashMap<Long, Category>();
        var sellerMap = new HashMap<Long, User>();
        categories.findAllById(page.stream().map(p -> p.categoryId).distinct().toList())
                .forEach(c -> categoryMap.put(c.id, c));
        users.findAllById(page.stream().map(p -> p.sellerId).distinct().toList())
                .forEach(u -> sellerMap.put(u.getId(), u));
        var pictures = imageGroups(page.stream().map(p -> p.id).toList());
        var favoriteIds = favoriteIds(page.stream().map(p -> p.id).toList());
        return page.stream().map(p -> view(p, categoryMap.get(p.categoryId), sellerMap.get(p.sellerId),
                pictures.getOrDefault(p.id, List.of()), favoriteIds.contains(p.id))).toList();
    }

    private Set<Long> favoriteIds(Collection<Long> ids) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof PlatformUser principal)) return Set.of();
        return new HashSet<>(favorites.productIds(principal.getId(), ids));
    }

    private Map<Long, List<ProductImage>> imageGroups(Collection<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return images.findByProductIdInOrderByProductIdAscSortOrderAscIdAsc(ids).stream()
                .collect(java.util.stream.Collectors.groupingBy(i -> i.productId));
    }

    private View view(Product p, Category category, User seller, List<ProductImage> pictures, boolean favorited) {
        return new View(p.id, p.title, p.description, p.categoryId, category.name, category.enabled,
                p.price, p.originalPrice, p.condition, p.location, p.status,
                new Seller(seller.getId(), seller.getNickname(),
                        seller.getAvatarFileId() == null ? null : "/api/files/" + seller.getAvatarFileId()),
                pictures.stream().map(i -> new Image(i.fileId, "/api/files/" + i.fileId)).toList(),
                p.deleted, p.createdAt, p.updatedAt, favorited);
    }

    private static BusinessException missing() {
        return new BusinessException(HttpStatus.NOT_FOUND, "商品不存在或暂不可见");
    }

    private static BusinessException conflict(String message) {
        return new BusinessException(HttpStatus.CONFLICT, message);
    }
}
