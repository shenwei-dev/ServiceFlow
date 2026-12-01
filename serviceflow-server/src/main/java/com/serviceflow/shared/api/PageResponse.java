package com.serviceflow.shared.api;

import java.util.List;




public record PageResponse<T>(
        List<T> items,
        int page,
        int size,
        long total,
        long totalPages,
        boolean truncated) {

    public static <T> PageResponse<T> of(List<T> items, int page, int size, long total) {
        long totalPages = size <= 0 ? 0 : (total + size - 1) / size;
        boolean truncated = (long) page * size < total;
        return new PageResponse<>(items, page, size, total, totalPages, truncated);
    }
}
