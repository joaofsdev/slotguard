package com.joaofsdev.scheduling.shared.paging;

/**
 * Which page of a list to return. Our own small type instead of Spring Data's Pageable, so
 * application ports do not depend on Spring Data.
 *
 * @param page zero-based page number
 * @param size items per page, capped so no client can ask for the whole table at once
 */
public record PageQuery(int page, int size) {

    public static final int MAX_SIZE = 100;

    public PageQuery {
        if (page < 0) {
            throw new IllegalArgumentException("page must be >= 0");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new IllegalArgumentException("size must be between 1 and " + MAX_SIZE);
        }
    }
}
