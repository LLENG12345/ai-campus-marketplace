package com.example.marketplace_backend.file;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.*;
import com.example.marketplace_backend.auth.*;
import com.example.marketplace_backend.common.BusinessException;
import com.example.marketplace_backend.product.*;
import com.example.marketplace_backend.user.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.*;
import org.springframework.web.multipart.MultipartFile;

@Service
public class FileService {
    private final UploadedFileRepository files; private final CurrentUser current;
    private final ProductImageRepository images; private final ProductRepository products; private final UserRepository users;
    private final Path root;
    public FileService(UploadedFileRepository files,CurrentUser current,ProductImageRepository images,
                       ProductRepository products,UserRepository users,@Value("${app.files.directory:./storage/images}") String directory){
        this.files=files;this.current=current;this.images=images;this.products=products;this.users=users;
        root=Path.of(directory).toAbsolutePath().normalize();
    }
    public record View(Long id,String url,String contentType,long size){
        public static View from(UploadedFile f){return new View(f.id,"/api/files/"+f.id,f.contentType,f.byteSize);}
    }
    public record Content(byte[] bytes,String type){}
    @Transactional public View upload(MultipartFile input){
        if(input.isEmpty()||input.getSize()>5*1024*1024)throw bad("图片大小须在 1 字节至 5MB 之间");
        String mime=input.getContentType();
        if(!Set.of("image/png","image/jpeg").contains(mime==null?"":mime))throw bad("仅支持 PNG、JPEG 图片");
        Path path=null;boolean storing=false;
        try(var stream=ImageIO.createImageInputStream(input.getInputStream())){
            var readers=ImageIO.getImageReaders(stream);
            if(!readers.hasNext())throw bad("文件不是有效图片");
            var reader=readers.next();
            byte[] bytes;String type,extension;
            try{
                reader.setInput(stream);
                String format=reader.getFormatName().toLowerCase(Locale.ROOT);
                if(!Set.of("png","jpeg","jpg").contains(format))throw bad("图片实际格式不受支持");
                int w=reader.getWidth(0),h=reader.getHeight(0);
                if(w<1||h<1||w>8000||h>8000||(long)w*h>20_000_000)throw bad("图片尺寸过大");
                extension=format.equals("png")?"png":"jpg";type=extension.equals("png")?"image/png":"image/jpeg";
                if(!type.equals(mime))throw bad("图片格式与文件类型不一致");
                var decoded=reader.read(0);var buffer=new ByteArrayOutputStream();
                if(!ImageIO.write(decoded,extension,buffer))throw bad("无法读取图片");
                bytes=buffer.toByteArray();
                if(bytes.length>5*1024*1024)throw bad("处理后图片超过 5MB，请压缩后重试");
            }finally{reader.dispose();}
            storing=true;
            Files.createDirectories(root);
            UploadedFile file=new UploadedFile();file.ownerId=current.id();file.contentType=type;
            file.storageKey=UUID.randomUUID()+"."+extension;file.byteSize=bytes.length;
            path=resolve(file.storageKey);Files.write(path,bytes,StandardOpenOption.CREATE_NEW);
            final Path created=path;
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
                @Override public void afterCompletion(int status){if(status!=STATUS_COMMITTED)removeQuietly(created);}
            });
            files.saveAndFlush(file);return View.from(file);
        }catch(IOException ex){if(path!=null)removeQuietly(path);if(!storing)throw bad("图片已损坏或无法读取");throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR,"图片存储失败，请重试");}
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public UploadedFile requireOwned(Long id){
        if(id==null)throw bad("图片 ID 不能为空");
        UploadedFile f=files.lock(id).filter(v->!v.deleted).orElseThrow(()->new BusinessException(HttpStatus.NOT_FOUND,"图片不存在"));
        if(!f.ownerId.equals(current.id()))throw new BusinessException(HttpStatus.FORBIDDEN,"不能使用或删除他人的图片");
        return f;
    }
    @Transactional(readOnly=true) public Content read(Long id){
        UploadedFile f=files.findById(id).filter(v->!v.deleted).orElseThrow(()->new BusinessException(HttpStatus.NOT_FOUND,"图片不存在"));
        var authentication=SecurityContextHolder.getContext().getAuthentication();
        boolean privileged=authentication!=null&&authentication.getPrincipal() instanceof PlatformUser
                && (current.id().equals(f.ownerId)||current.get().getRole()==User.Role.ADMIN);
        boolean visible=users.existsByAvatarFileId(id)&&users.findById(f.ownerId).map(User::isEnabled).orElse(false);
        if(!visible) visible=images.findByFileId(id).flatMap(i->products.findById(i.productId))
                .filter(p->!p.deleted&&p.status==Product.Status.ON_SALE)
                .filter(p->users.findById(p.sellerId).map(User::isEnabled).orElse(false)).isPresent();
        if(!privileged&&!visible)throw new BusinessException(HttpStatus.NOT_FOUND,"图片不存在");
        try{return new Content(Files.readAllBytes(resolve(f.storageKey)),f.contentType);}
        catch(IOException ex){throw new BusinessException(HttpStatus.NOT_FOUND,"图片文件不可用");}
    }
    @Transactional public void delete(Long id){
        UploadedFile f=requireOwned(id);
        if(users.existsByAvatarFileId(id)||images.findByFileId(id).isPresent())throw new BusinessException(HttpStatus.CONFLICT,"图片仍在使用中，请先从头像或商品中移除");
        f.deleted=true;Path path=resolve(f.storageKey);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
            @Override public void afterCommit(){removeQuietly(path);}
        });
    }
    private Path resolve(String key){
        Path p=root.resolve(key).normalize();
        if(!p.getParent().equals(root))throw bad("非法文件路径");return p;
    }
    private static void removeQuietly(Path path){try{Files.deleteIfExists(path);}catch(IOException ignored){/* Metadata prevents future access; orphan may be removed offline. */}}
    private static BusinessException bad(String message){return new BusinessException(HttpStatus.BAD_REQUEST,message);}
}
