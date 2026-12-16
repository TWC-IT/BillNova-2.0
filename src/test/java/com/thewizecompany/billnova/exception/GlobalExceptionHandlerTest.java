package com.thewizecompany.billnova.exception;

import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GlobalExceptionHandlerTest {

    @RestController
    static class Thrower {
        @GetMapping("/not-found")
        void notFound() { throw new ResourceNotFoundException("Project", "42"); }

        @GetMapping("/duplicate")
        void duplicate() { throw new DuplicateResourceException("Client already exists"); }

        @GetMapping("/business")
        void business() { throw new BusinessException("Overbilling"); }

        @GetMapping("/optimistic")
        void optimistic() { throw new ObjectOptimisticLockingFailureException(Object.class, 1); }

        @GetMapping("/integrity")
        void integrity() { throw new DataIntegrityViolationException("duplicate key value violates unique constraint secret_name"); }

        @GetMapping("/constraint")
        void constraint() { throw new ConstraintViolationException("bad", Set.of()); }

        @GetMapping("/bad-credentials")
        void badCredentials() { throw new BadCredentialsException("x"); }

        @GetMapping("/locked")
        void locked() { throw new LockedException("locked out"); }

        @GetMapping("/disabled")
        void disabled() { throw new DisabledException("disabled"); }

        @GetMapping("/denied")
        void denied() { throw new AccessDeniedException("no"); }

        @GetMapping("/boom")
        void boom() { throw new IllegalStateException("database password is hunter2"); }

        @GetMapping(value = "/pdf", produces = "application/pdf")
        byte[] pdf() { throw new BusinessException("Provide template id or set a default template"); }

        @PostMapping("/validate")
        void validate(@Valid @RequestBody Body body) { }
    }

    static class Body {
        @NotBlank(message = "name is required")
        public String name;
        public void setName(String name) { this.name = name; }
        public String getName() { return name; }
    }

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new Thrower())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void resourceNotFoundIs404() throws Exception {
        mvc.perform(get("/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorCode").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Project not found: 42"));
    }

    @Test
    void duplicateIs409() throws Exception {
        mvc.perform(get("/duplicate"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DUPLICATE_RESOURCE"));
    }

    @Test
    void businessRuleViolationIs422NotA500() throws Exception {
        // Regression: BusinessException had no handler and surfaced as "Unhandled exception" / HTTP 500.
        mvc.perform(get("/business"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("BUSINESS_RULE_VIOLATION"))
                .andExpect(jsonPath("$.message").value("Overbilling"));
    }

    @Test
    void optimisticLockIs409() throws Exception {
        mvc.perform(get("/optimistic"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CONCURRENT_MODIFICATION"));
    }

    @Test
    void dataIntegrityIs409AndDoesNotLeakSqlDetails() throws Exception {
        mvc.perform(get("/integrity"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DATA_CONFLICT"))
                .andExpect(jsonPath("$.message", not(containsString("secret_name"))));
    }

    @Test
    void constraintViolationIs400() throws Exception {
        mvc.perform(get("/constraint"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
    }

    @Test
    void badCredentialsIs401WithGenericMessage() throws Exception {
        mvc.perform(get("/bad-credentials"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.message").value("Invalid credentials"));
    }

    @Test
    void lockedIs423() throws Exception {
        mvc.perform(get("/locked"))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_LOCKED"));
    }

    @Test
    void disabledIs403() throws Exception {
        mvc.perform(get("/disabled"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_DISABLED"));
    }

    @Test
    void accessDeniedIs403() throws Exception {
        mvc.perform(get("/denied")).andExpect(status().isForbidden());
    }

    @Test
    void unexpectedErrorIs500WithCorrelationIdAndNoInternalDetails() throws Exception {
        mvc.perform(get("/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.errorCode").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty())
                .andExpect(jsonPath("$.message", not(containsString("hunter2"))));
    }

    @Test
    void beanValidationFailureIs400WithFieldMessage() throws Exception {
        mvc.perform(post("/validate").contentType(APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("name: name is required"));
    }

    @Test
    void errorsAreJsonEvenWhenTheClientAskedForAPdf() throws Exception {
        // Regression: GET invoice PDF with "Accept: application/pdf" and no default template ended in
        // HttpMediaTypeNotAcceptableException (HTTP 500) instead of the 422 business error.
        mvc.perform(get("/pdf").accept("application/pdf"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().contentTypeCompatibleWith(APPLICATION_JSON))
                .andExpect(jsonPath("$.message").value("Provide template id or set a default template"));
    }

    @Test
    void malformedJsonIs400() throws Exception {
        mvc.perform(post("/validate").contentType(APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("BAD_REQUEST"));
    }
}
