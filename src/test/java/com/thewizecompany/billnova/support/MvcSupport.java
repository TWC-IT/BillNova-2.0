package com.thewizecompany.billnova.support;

import com.thewizecompany.billnova.exception.GlobalExceptionHandler;
import com.thewizecompany.billnova.responses.PageResponse;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

/** Standalone MockMvc (no Spring context, no database) with the real exception handler attached. */
public final class MvcSupport {

    private MvcSupport() {
    }

    public static MockMvc mvc(Object... controllers) {
        return MockMvcBuilders.standaloneSetup(controllers)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    public static <T> PageResponse<T> page(List<T> content) {
        return PageResponse.from(new PageImpl<>(content, PageRequest.of(0, 10), content.size()));
    }
}
