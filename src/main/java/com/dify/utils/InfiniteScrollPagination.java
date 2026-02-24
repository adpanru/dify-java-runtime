package com.dify.utils;

import lombok.Data;

import java.util.List;

/**
 * Infinite scroll pagination
 * Corresponding to Python implementation: InfiniteScrollPagination
 */
@Data
public class InfiniteScrollPagination<T> {

    private List<T> data;
    private int limit;
    private boolean hasMore;

    /**
     * Constructor
     * @param data data
     * @param limit limit
     * @param hasMore has more
     */
    public InfiniteScrollPagination(List<T> data, int limit, boolean hasMore) {
        this.data = data;
        this.limit = limit;
        this.hasMore = hasMore;
    }
}
