package com.example.marketplace_backend.favorite;

import java.time.Instant;
import com.example.marketplace_backend.auth.CurrentUser;
import com.example.marketplace_backend.common.*;
import com.example.marketplace_backend.product.ProductService;
import com.example.marketplace_backend.user.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FavoriteService {
    private final FavoriteRepository favorites;
    private final CurrentUser current;
    private final ProductService products;
    private final UserRepository users;

    public FavoriteService(FavoriteRepository favorites, CurrentUser current,
                           ProductService products, UserRepository users) {
        this.favorites = favorites;
        this.current = current;
        this.products = products;
        this.users = users;
    }

    public record State(Long productId, boolean favorited) {}
    public record Entry(Long productId, Instant favoritedAt, String availability,
                        boolean detailAccessible, ProductService.View product) {}

    @Transactional(readOnly = true)
    public State state(Long productId) {
        return new State(productId, favorites.existsByUserIdAndProductId(current.id(), productId));
    }

    @Transactional
    public State add(Long productId) {
        Long me = current.id();
        products.lockForFavorite(productId, me);
        if (favorites.findByUserIdAndProductId(me, productId).isEmpty()) {
            favorites.saveAndFlush(new Favorite(me, productId));
        }
        return new State(productId, true);
    }

    @Transactional
    public State remove(Long productId) {
        Long me = current.id();
        // Serialize per-user add/remove without locking products(id) or acquiring a PK supremum gap lock.
        users.findForUpdate(me).orElseThrow(() -> new BusinessException(HttpStatus.UNAUTHORIZED, "请先登录"));
        // An empty range DELETE can block an unrelated user's insert in InnoDB.
        favorites.findByUserIdAndProductId(me, productId).ifPresent(favorites::delete);
        return new State(productId, false);
    }

    @Transactional(readOnly = true)
    public PageResponse<Entry> mine(int page, int size) {
        var request = PageResponse.request(page, size);
        var result = favorites.findByUserId(current.id(), request);
        var previews = products.favoritePreviews(result.getContent().stream().map(f -> f.productId).toList());
        return PageResponse.from(result.map(f -> {
            var preview = previews.get(f.productId);
            return new Entry(f.productId, f.createdAt, preview == null ? "UNAVAILABLE" : preview.availability(),
                    preview != null && preview.detailAccessible(), preview == null ? null : preview.product());
        }));
    }
}
