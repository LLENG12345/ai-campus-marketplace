package com.example.marketplace_backend.product;

import java.math.BigDecimal;
import java.util.Locale;
import com.example.marketplace_backend.common.*;
import com.example.marketplace_backend.user.User;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;

/** The public catalog's single search contract; callers cannot supply visibility or SQL ordering. */
public record ProductSearch(String keyword, Long categoryId, BigDecimal minPrice, BigDecimal maxPrice,
                            Product.Condition condition, Order sort) {
    public enum Order { LATEST, PRICE_ASC, PRICE_DESC }

    public Specification<Product> specification() {
        if (keyword != null && keyword.length() > 100) throw bad("搜索词不能超过 100 字符");
        if (categoryId != null && categoryId < 1) throw bad("分类 ID 必须为正整数");
        validatePrice(minPrice); validatePrice(maxPrice);
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0)
            throw bad("最低价格不能高于最高价格");
        String text = keyword == null ? "" : keyword.strip().toLowerCase(Locale.ROOT);
        String term = "%" + text.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        return (r, q, b) -> {
            // Scalar PK lookup preserves ordered LIMIT scans (verified with MySQL EXPLAIN ANALYZE).
            var enabled = q.subquery(Boolean.class);
            var seller = enabled.from(User.class);
            enabled.select(seller.get("enabled")).where(b.equal(seller.get("id"), r.get("sellerId")));
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            predicates.add(b.isFalse(r.get("deleted")));
            predicates.add(b.equal(r.get("status"), Product.Status.ON_SALE));
            predicates.add(b.equal(enabled, true));
            if (!text.isEmpty()) predicates.add(b.or(b.like(b.lower(r.get("title")), term, '!'),
                    b.like(b.lower(r.get("description")), term, '!')));
            if (categoryId != null) predicates.add(b.equal(r.get("categoryId"), categoryId));
            if (minPrice != null) predicates.add(b.greaterThanOrEqualTo(r.get("price"), minPrice));
            if (maxPrice != null) predicates.add(b.lessThanOrEqualTo(r.get("price"), maxPrice));
            if (condition != null) predicates.add(b.equal(r.get("condition"), condition));
            return b.and(predicates.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
    }

    public Pageable pageable(int page, int size) {
        var validated = PageResponse.request(page, size);
        Sort order = switch (sort == null ? Order.LATEST : sort) {
            case LATEST -> Sort.by(Sort.Direction.DESC, "createdAt", "id");
            case PRICE_ASC -> Sort.by(Sort.Direction.ASC, "price", "id");
            case PRICE_DESC -> Sort.by(Sort.Direction.DESC, "price", "id");
        };
        return PageRequest.of(validated.getPageNumber(), validated.getPageSize(), order);
    }

    private static void validatePrice(BigDecimal price) {
        if (price != null && (price.signum() < 0 || price.compareTo(new BigDecimal("99999999.99")) > 0
                || price.scale() > 2)) throw bad("价格须为 0～99999999.99，最多两位小数");
    }
    private static BusinessException bad(String message) { return new BusinessException(HttpStatus.BAD_REQUEST, message); }
}
