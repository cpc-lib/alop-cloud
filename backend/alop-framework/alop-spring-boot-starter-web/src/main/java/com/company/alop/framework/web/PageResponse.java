package com.company.alop.framework.web;

import java.util.List;
import java.util.Objects;

/**
 * Immutable paginated query response.
 */
public record PageResponse<T>(List<T> items, int pageNumber, int pageSize, long totalElements) {

    public PageResponse {
        items = items == null ? List.of() : List.copyOf(items);
        if (pageNumber < 1) {
            throw new IllegalArgumentException("pageNumber must be at least 1");
        }
        if (pageSize < 1 || pageSize > PageRequest.MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("pageSize must be between 1 and " + PageRequest.MAX_PAGE_SIZE);
        }
        if (totalElements < 0) {
            throw new IllegalArgumentException("totalElements must not be negative");
        }
    }

    public int totalPages() {
        if (totalElements == 0) {
            return 0;
        }
        return (int) Math.ceil((double) totalElements / pageSize);
    }

    public boolean hasNext() {
        return pageNumber < totalPages();
    }

    public static <T> PageResponse<T> of(List<T> items, PageRequest request, long totalElements) {
        Objects.requireNonNull(request, "request must not be null");
        return new PageResponse<>(items, request.pageNumber(), request.pageSize(), totalElements);
    }

    public static <T> PageResponse<T> empty(PageRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        return new PageResponse<>(List.of(), request.pageNumber(), request.pageSize(), 0L);
    }
}
