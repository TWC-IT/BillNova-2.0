package com.thewizecompany.billnova.util;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PageableFactoryTest {

    private static final Set<String> ALLOWED = Set.of("createdAt", "name");

    @Test
    void usesValidInputs() {
        Pageable p = PageableFactory.of(2, 25, "name", "asc", ALLOWED, "createdAt");
        assertThat(p.getPageNumber()).isEqualTo(2);
        assertThat(p.getPageSize()).isEqualTo(25);
        assertThat(p.getSort().getOrderFor("name").getDirection()).isEqualTo(Sort.Direction.ASC);
    }

    @Test
    void defaultsToDescending() {
        Pageable p = PageableFactory.of(0, 10, "name", "whatever", ALLOWED, "createdAt");
        assertThat(p.getSort().getOrderFor("name").getDirection()).isEqualTo(Sort.Direction.DESC);
    }

    @Test
    void unknownSortFieldFallsBackToDefault() {
        Pageable p = PageableFactory.of(0, 10, "passwordHash", "asc", ALLOWED, "createdAt");
        assertThat(p.getSort().getOrderFor("createdAt")).isNotNull();
        assertThat(p.getSort().getOrderFor("passwordHash")).isNull();
    }

    @Test
    void nullSortFieldFallsBackToDefault() {
        Pageable p = PageableFactory.of(0, 10, null, null, ALLOWED, "createdAt");
        assertThat(p.getSort().getOrderFor("createdAt")).isNotNull();
    }

    @Test
    void negativePageIsClampedToZero() {
        assertThat(PageableFactory.of(-5, 10, "name", "asc", ALLOWED, "createdAt").getPageNumber()).isZero();
    }

    @Test
    void oversizedPageIsClamped() {
        assertThat(PageableFactory.of(0, 1_000_000, "name", "asc", ALLOWED, "createdAt").getPageSize())
                .isEqualTo(PageableFactory.MAX_PAGE_SIZE);
    }

    @Test
    void zeroOrNegativeSizeUsesDefault() {
        assertThat(PageableFactory.of(0, 0, "name", "asc", ALLOWED, "createdAt").getPageSize())
                .isEqualTo(PageableFactory.DEFAULT_PAGE_SIZE);
        assertThat(PageableFactory.of(0, -3, "name", "asc", ALLOWED, "createdAt").getPageSize())
                .isEqualTo(PageableFactory.DEFAULT_PAGE_SIZE);
    }
}
