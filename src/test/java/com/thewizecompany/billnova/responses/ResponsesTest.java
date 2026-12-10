package com.thewizecompany.billnova.responses;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ResponsesTest {

    @Test
    void pageResponseReportsTotalElementsNotPageSize() {
        // Regression: totalElements used getNumberOfElements() (items on this page).
        PageImpl<String> page = new PageImpl<>(List.of("a", "b"), PageRequest.of(1, 2), 45);

        PageResponse<String> response = PageResponse.from(page);

        assertThat(response.getTotalElements()).isEqualTo(45L);
        assertThat(response.getContent()).containsExactly("a", "b");
        assertThat(response.getPage()).isEqualTo(1);
        assertThat(response.getSize()).isEqualTo(2);
        assertThat(response.getTotalPages()).isEqualTo(23);
    }

    @Test
    void okWrapsData() {
        ApiResponse<Integer> response = ApiResponse.ok(42);
        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getData()).isEqualTo(42);
    }

    @Test
    void okWithMessageOnly() {
        ApiResponse<Void> response = ApiResponse.ok("done");
        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getMessage()).isEqualTo("done");
    }
}
