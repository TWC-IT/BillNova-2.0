package com.thewizecompany.billnova.security;

import com.thewizecompany.billnova.support.TestData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class JwtAuthFilterTest {

    private JwtUtil jwtUtil;
    private JwtAuthFilter filter;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;
    private MockFilterChain chain;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        jwtUtil = new JwtUtil(TestData.props());
        filter = new JwtAuthFilter(jwtUtil);
        request = new MockHttpServletRequest();
        response = new MockHttpServletResponse();
        chain = new MockFilterChain();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private Authentication run(String authorizationHeader) throws Exception {
        if (authorizationHeader != null) {
            request.addHeader("Authorization", authorizationHeader);
        }
        filter.doFilter(request, response, chain);
        assertThat(chain.getRequest()).as("the chain must always continue").isNotNull();
        return SecurityContextHolder.getContext().getAuthentication();
    }

    @Test
    void noHeaderLeavesRequestAnonymous() throws Exception {
        assertThat(run(null)).isNull();
    }

    @Test
    void nonBearerHeaderIsIgnored() throws Exception {
        assertThat(run("Basic abc")).isNull();
    }

    @Test
    void validAccessTokenAuthenticatesWithUsernameAndRole() throws Exception {
        String token = jwtUtil.generateAccessToken(UUID.randomUUID(), "twc-admin", "ADMIN");

        Authentication auth = run("Bearer " + token);

        assertThat(auth).isNotNull();
        assertThat(auth.getPrincipal()).isEqualTo("twc-admin");
        assertThat(auth.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_ADMIN");
    }

    @Test
    void invalidTokenStaysAnonymous() throws Exception {
        assertThat(run("Bearer not.a.jwt")).isNull();
    }

    @Test
    void refreshTokenIsNotAcceptedAsAccessToken() throws Exception {
        String refresh = jwtUtil.generateRefreshToken(UUID.randomUUID());
        assertThat(run("Bearer " + refresh)).isNull();
    }

    @Test
    void passwordResetTokenDoesNotAuthenticate() throws Exception {
        // Regression: this token used to authenticate as a principal-less "ROLE_null" user.
        String reset = jwtUtil.generateForgotPasswordToken(UUID.randomUUID(), "fp");
        assertThat(run("Bearer " + reset)).isNull();
    }
}
