package com.thewizecompany.billnova.util;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.Set;

/**
 * Builds {@link Pageable}s from untrusted query parameters.
 * Page size is clamped and the sort column must be on a whitelist, otherwise a client could trigger
 * a 500 (unknown property), sort on internal columns or request millions of rows in one go.
 */
public final class PageableFactory {

    public static final int MAX_PAGE_SIZE = 100;
    public static final int DEFAULT_PAGE_SIZE = 10;

    private PageableFactory() {
    }

    public static Pageable of(int page, int size, String sortBy, String sortDir,
                              Set<String> allowedSortFields, String defaultSortField) {
        int safePage = Math.max(page, 0);
        int safeSize = size < 1 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
        String field = (sortBy != null && allowedSortFields.contains(sortBy)) ? sortBy : defaultSortField;
        Sort sort = "asc".equalsIgnoreCase(sortDir) ? Sort.by(field).ascending() : Sort.by(field).descending();
        return PageRequest.of(safePage, safeSize, sort);
    }
}
