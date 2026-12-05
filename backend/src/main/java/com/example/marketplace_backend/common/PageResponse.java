package com.example.marketplace_backend.common;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;

public record PageResponse<T>(List<T> records, long total, int page, int size) {
    public static PageRequest request(int page, int size) {
        if (page < 1 || size < 1 || size > 100) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "页码至少为 1，每页数量为 1～100");
        }
        if (((long) page - 1) * size > Integer.MAX_VALUE) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "页码过大，请缩小页码");
        }
        return PageRequest.of(page - 1, size, Sort.by(Sort.Direction.DESC, "id"));
    }

    public static <T> PageResponse<T> from(Page<T> result) {
        return new PageResponse<>(result.getContent(), result.getTotalElements(),
                result.getNumber() + 1, result.getSize());
    }
}
