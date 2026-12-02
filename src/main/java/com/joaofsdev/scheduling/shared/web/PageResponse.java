package com.joaofsdev.scheduling.shared.web;

import com.joaofsdev.scheduling.shared.paging.PageResult;
import java.util.List;

/** JSON shape of every paginated list in the API. */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

    public static <T> PageResponse<T> from(PageResult<T> result) {
        return new PageResponse<>(result.items(), result.page(), result.size(), result.totalElements(),
                result.totalPages());
    }
}
