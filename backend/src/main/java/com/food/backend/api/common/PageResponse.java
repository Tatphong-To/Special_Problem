package com.food.backend.api.common;

import org.springframework.data.domain.Page;

import java.util.List;
import java.util.function.Function;

/**
 * รูปแบบ pagination ที่ frontend ใช้ — เสถียรกว่า Spring `Page` JSON ดิบ (shape เปลี่ยนข้าม Boot version).
 * page = 0-indexed.
 */
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext
) {

    public static <T> PageResponse<T> of(Page<T> p) {
        return new PageResponse<>(p.getContent(), p.getNumber(), p.getSize(),
                p.getTotalElements(), p.getTotalPages(), p.hasNext());
    }

    public static <E, T> PageResponse<T> of(Page<E> p, Function<E, T> mapper) {
        return new PageResponse<>(p.getContent().stream().map(mapper).toList(), p.getNumber(),
                p.getSize(), p.getTotalElements(), p.getTotalPages(), p.hasNext());
    }
}
