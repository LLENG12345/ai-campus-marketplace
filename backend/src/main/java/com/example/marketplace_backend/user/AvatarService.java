package com.example.marketplace_backend.user;

import com.example.marketplace_backend.auth.CurrentUser;
import com.example.marketplace_backend.common.BusinessException;
import com.example.marketplace_backend.file.FileService;
import com.example.marketplace_backend.product.ProductImageRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AvatarService {
    private final UserRepository users;
    private final CurrentUser current;
    private final FileService files;
    private final ProductImageRepository images;

    public AvatarService(UserRepository users, CurrentUser current, FileService files, ProductImageRepository images) {
        this.users = users;
        this.current = current;
        this.files = files;
        this.images = images;
    }

    @Transactional
    public UserView set(Long fileId) {
        User user = users.findForUpdate(current.id())
                .orElseThrow(() -> new BusinessException(HttpStatus.UNAUTHORIZED, "请先登录"));
        if (fileId != null) {
            files.requireOwned(fileId);
            if (images.findByFileId(fileId).isPresent()) {
                throw new BusinessException(HttpStatus.CONFLICT, "商品图片不能同时用作头像");
            }
        }
        user.setAvatarFileId(fileId);
        users.flush();
        return UserView.from(user);
    }
}
