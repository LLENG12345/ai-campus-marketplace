package com.example.marketplace_backend.file;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import javax.imageio.*;
import com.example.marketplace_backend.auth.*;
import com.example.marketplace_backend.common.BusinessException;
import com.example.marketplace_backend.product.*;
import com.example.marketplace_backend.trade.*;
import com.example.marketplace_backend.user.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.*;
import org.springframework.web.multipart.MultipartFile;

@Service
public class FileService {
    private static final List<Trade.Status> BUYER_READABLE_TRADES = List.of(Trade.Status.ACCEPTED, Trade.Status.COMPLETED);
    private final UploadedFileRepository files;
    private final CurrentUser current;
    private final ProductImageRepository images;
    private final ProductRepository products;
    private final UserRepository users;
    private final TradeRepository trades;
    private final Path root;
    private final long maxFilesPerUser;
    private final long maxBytesPerUser;
    private final int maxDimension;
    private final long maxPixels;
    private final Semaphore decodePermits;
    private final TransactionTemplate uploadTransaction;

    public FileService(UploadedFileRepository files, CurrentUser current, ProductImageRepository images,
                       ProductRepository products, UserRepository users, TradeRepository trades,
                       PlatformTransactionManager transactions,
                       @Value("${app.files.directory:./storage/images}") String directory,
                       @Value("${app.files.max-per-user:200}") long maxFilesPerUser,
                       @Value("${app.files.max-bytes-per-user:209715200}") long maxBytesPerUser,
                       @Value("${app.files.max-dimension:4096}") int maxDimension,
                       @Value("${app.files.max-pixels:12000000}") long maxPixels,
                       @Value("${app.files.max-concurrent-decodes:4}") int maxConcurrentDecodes) {
        this.files = files;
        this.current = current;
        this.images = images;
        this.products = products;
        this.users = users;
        this.trades = trades;
        this.root = Path.of(directory).toAbsolutePath().normalize();
        this.maxFilesPerUser = maxFilesPerUser;
        this.maxBytesPerUser = maxBytesPerUser;
        this.maxDimension = maxDimension;
        this.maxPixels = maxPixels;
        this.decodePermits = new Semaphore(Math.max(1, maxConcurrentDecodes), true);
        this.uploadTransaction = new TransactionTemplate(transactions);
        this.uploadTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public record View(Long id, String url, String contentType, long size) {
        public static View from(UploadedFile f) {
            return new View(f.id, "/api/files/" + f.id, f.contentType, f.byteSize);
        }
    }

    public record Descriptor(Path path, String type) {}

    public View upload(MultipartFile input) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalTransactionStateException("Image decoding requires a transaction-free caller");
        }
        if (input.isEmpty() || input.getSize() > 5 * 1024 * 1024) {
            throw bad("图片大小须在 1 字节至 5MB 之间");
        }
        String rawMime = input.getContentType();
        String mime = rawMime == null ? "" : rawMime.split(";")[0].strip().toLowerCase(Locale.ROOT);
        if (!Set.of("image/png", "image/jpeg").contains(mime)) {
            throw bad("仅支持 PNG、JPEG 图片");
        }
        Long ownerId = current.id();
        checkQuota(ownerId, input.getSize());
        EncodedImage encoded = decode(input, mime);
        return uploadTransaction.execute(status -> store(ownerId, encoded));
    }

    private record EncodedImage(byte[] bytes, String contentType, String extension) {}

    private EncodedImage decode(MultipartFile input, String mime) {
        try {
            decodePermits.acquire();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "图片处理繁忙，请稍后重试");
        }
        try {
            try (var stream = ImageIO.createImageInputStream(input.getInputStream())) {
                if (stream == null) throw bad("文件不是有效图片");
                var readers = ImageIO.getImageReaders(stream);
                if (!readers.hasNext()) throw bad("文件不是有效图片");
                var reader = readers.next();
                try {
                    reader.setInput(stream);
                    String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                    if (!Set.of("png", "jpeg", "jpg").contains(format)) {
                        throw bad("图片实际格式不受支持");
                    }
                    int w = reader.getWidth(0);
                    int h = reader.getHeight(0);
                    if (w < 1 || h < 1 || w > maxDimension || h > maxDimension || (long) w * h > maxPixels) {
                        throw bad("图片尺寸过大");
                    }
                    String extension = format.equals("png") ? "png" : "jpg";
                    String type = extension.equals("png") ? "image/png" : "image/jpeg";
                    if (!type.equals(mime)) {
                        throw bad("图片格式与文件类型不一致");
                    }
                    var decoded = reader.read(0);
                    if (decoded == null) {
                        throw bad("无法读取图片");
                    }
                    var buffer = new ByteArrayOutputStream();
                    if (!ImageIO.write(decoded, extension, buffer)) {
                        throw bad("无法读取图片");
                    }
                    byte[] bytes = buffer.toByteArray();
                    if (bytes.length > 5 * 1024 * 1024) {
                        throw bad("处理后图片超过 5MB，请压缩后重试");
                    }
                    return new EncodedImage(bytes, type, extension);
                } finally {
                    reader.dispose();
                }
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw bad("图片已损坏或无法读取");
        } finally {
            decodePermits.release();
        }
    }

    private View store(Long ownerId, EncodedImage encoded) {
        if (!users.findForUpdate(ownerId).map(User::isEnabled).orElse(false)) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "登录状态已失效，请重新登录");
        }
        checkQuota(ownerId, encoded.bytes().length);
        Path created = null;
        try {
            Files.createDirectories(root);
            UploadedFile file = new UploadedFile();
            file.ownerId = ownerId;
            file.contentType = encoded.contentType();
            file.storageKey = UUID.randomUUID() + "." + encoded.extension();
            file.byteSize = encoded.bytes().length;
            Path path = resolve(file.storageKey);
            try (var output = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW)) {
                created = path;
                output.write(encoded.bytes());
            }
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) removeQuietly(path);
                }
            });
            files.saveAndFlush(file);
            return View.from(file);
        } catch (IOException ex) {
            if (created != null) removeQuietly(created);
            throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "图片存储失败，请重试");
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UploadedFile requireOwned(Long id) {
        if (id == null) throw bad("图片 ID 不能为空");
        UploadedFile f = files.lock(id).filter(v -> !v.deleted)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "图片不存在"));
        if (!f.ownerId.equals(current.id())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "不能使用或删除他人的图片");
        }
        return f;
    }

    @Transactional(readOnly = true)
    public Descriptor authorizeRead(Long id) {
        UploadedFile f = files.findById(id).filter(v -> !v.deleted)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "图片不存在"));
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        PlatformUser principal = authentication != null && authentication.getPrincipal() instanceof PlatformUser p ? p : null;
        boolean privileged = principal != null
                && (principal.getId().equals(f.ownerId) || principal.getRole() == User.Role.ADMIN);
        if (!privileged) {
            boolean visible = users.existsByAvatarFileId(id)
                    && users.findById(f.ownerId).map(User::isEnabled).orElse(false);
            if (!visible) {
                visible = images.findByFileId(id)
                        .flatMap(i -> products.findById(i.productId))
                        .filter(p -> !p.deleted)
                        .filter(p -> isProductImageVisibleTo(p, principal))
                        .isPresent();
            }
            if (!visible) {
                throw new BusinessException(HttpStatus.NOT_FOUND, "图片不存在");
            }
        }
        return new Descriptor(resolve(f.storageKey), f.contentType);
    }

    private boolean isProductImageVisibleTo(Product p, PlatformUser principal) {
        if (p.status == Product.Status.ON_SALE) {
            return users.findById(p.sellerId).map(User::isEnabled).orElse(false);
        }
        if (principal != null && (p.status == Product.Status.RESERVED || p.status == Product.Status.SOLD)) {
            return trades.existsByProductIdAndBuyerIdAndStatusIn(p.id, principal.getId(), BUYER_READABLE_TRADES);
        }
        return false;
    }

    @Transactional
    public void delete(Long id) {
        UploadedFile f = requireOwned(id);
        if (users.existsByAvatarFileId(id) || images.findByFileId(id).isPresent()) {
            throw new BusinessException(HttpStatus.CONFLICT, "图片仍在使用中，请先从头像或商品中移除");
        }
        f.deleted = true;
        Path path = resolve(f.storageKey);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                removeQuietly(path);
            }
        });
    }

    @Transactional
    public boolean purgeOrphan(Long id) {
        Optional<UploadedFile> candidate = files.lock(id).filter(v -> !v.deleted);
        if (candidate.isEmpty()) return false;
        if (users.existsByAvatarFileId(id) || images.findByFileId(id).isPresent()) return false;
        UploadedFile f = candidate.get();
        f.deleted = true;
        Path path = resolve(f.storageKey);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                removeQuietly(path);
            }
        });
        return true;
    }

    private void checkQuota(Long ownerId, long incomingBytes) {
        if (files.countByOwnerIdAndDeletedFalse(ownerId) >= maxFilesPerUser) {
            throw new BusinessException(HttpStatus.PAYLOAD_TOO_LARGE, "图片上传数量已达上限，请清理未使用的图片");
        }
        if (files.sumByteSizeByOwnerIdAndDeletedFalse(ownerId) + incomingBytes > maxBytesPerUser) {
            throw new BusinessException(HttpStatus.PAYLOAD_TOO_LARGE, "图片存储空间已达上限，请清理未使用的图片");
        }
    }

    private Path resolve(String key) {
        Path p = root.resolve(key).normalize();
        if (!Objects.equals(p.getParent(), root)) throw bad("非法文件路径");
        return p;
    }

    private static void removeQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            /* Metadata prevents future access; orphan may be removed offline. */
        }
    }

    private static BusinessException bad(String message) {
        return new BusinessException(HttpStatus.BAD_REQUEST, message);
    }
}
