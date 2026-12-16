package com.thewizecompany.billnova.controller;

import com.thewizecompany.billnova.dto.AuthResult;
import com.thewizecompany.billnova.enums.Role;
import com.thewizecompany.billnova.exception.GlobalExceptionHandler;
import com.thewizecompany.billnova.service.AuthService;
import com.thewizecompany.billnova.support.TestData;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

    @Mock AuthService authService;
    private MockEnvironment environment;
    private MockMvc mvc;

    private AuthResult result() {
        return AuthResult.builder().accessToken("access-jwt").refreshToken("refresh.jwt+/=").accessTokenExpiryMs(900000)
                .userId(UUID.randomUUID()).fullName("System Admin").username("twc-admin").role(Role.ADMIN).build();
    }

    @BeforeEach
    void setUp() {
        environment = new MockEnvironment();
        mvc = MockMvcBuilders.standaloneSetup(new AuthController(authService, TestData.props(), environment))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void loginReturnsAccessTokenInBodyAndRefreshTokenOnlyInAnHttpOnlyCookie() throws Exception {
        when(authService.login(any(), any(), any())).thenReturn(result());

        mvc.perform(post("/api/v2/auth/login").contentType(APPLICATION_JSON)
                        .content("{\"username\":\"twc-admin\",\"password\":\"Admin@123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").value("access-jwt"))
                .andExpect(jsonPath("$.data.username").value("twc-admin"))
                .andExpect(jsonPath("$.data.refreshToken").doesNotExist())
                .andExpect(header().string("Set-Cookie", containsString("refreshToken=")))
                .andExpect(header().string("Set-Cookie", containsString("HttpOnly")))
                .andExpect(header().string("Set-Cookie", containsString("SameSite=Lax")))
                .andExpect(header().string("Set-Cookie", containsString("Path=/api/v2/auth")))
                .andExpect(header().string("Set-Cookie", not(containsString("Secure"))));
    }

    @Test
    void cookieIsSecureInProduction() throws Exception {
        environment.setActiveProfiles("prod");
        when(authService.login(any(), any(), any())).thenReturn(result());

        mvc.perform(post("/api/v2/auth/login").contentType(APPLICATION_JSON)
                        .content("{\"username\":\"twc-admin\",\"password\":\"Admin@123\"}"))
                .andExpect(header().string("Set-Cookie", containsString("Secure")));
    }

    @Test
    void sameSiteNoneIsConfigurableAndForcesSecureEvenOutsideProd() throws Exception {
        MockMvc crossSite = MockMvcBuilders.standaloneSetup(new AuthController(authService, crossSiteProps(), environment))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        when(authService.login(any(), any(), any())).thenReturn(result());

        crossSite.perform(post("/api/v2/auth/login").contentType(APPLICATION_JSON)
                        .content("{\"username\":\"twc-admin\",\"password\":\"Admin@123\"}"))
                .andExpect(header().string("Set-Cookie", containsString("SameSite=None")))
                .andExpect(header().string("Set-Cookie", containsString("Secure")));

        // the clearing cookie must carry the same attributes or the browser will not overwrite the original
        crossSite.perform(post("/api/v2/auth/logout"))
                .andExpect(header().string("Set-Cookie", containsString("SameSite=None")))
                .andExpect(header().string("Set-Cookie", containsString("Secure")))
                .andExpect(header().string("Set-Cookie", containsString("Max-Age=0")));
    }

    private com.thewizecompany.billnova.config.AppProperties crossSiteProps() {
        com.thewizecompany.billnova.config.AppProperties p = TestData.props();
        p.getSecurity().getCookie().setSameSite("None");
        return p;
    }

    @Test
    void loginValidatesBody() throws Exception {
        mvc.perform(post("/api/v2/auth/login").contentType(APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        verify(authService, never()).login(any(), any(), any());
    }

    @Test
    void badCredentialsIs401AndLockedIs423() throws Exception {
        when(authService.login(any(), any(), any()))
                .thenThrow(new BadCredentialsException("Invalid credentials"))
                .thenThrow(new LockedException("locked"));
        String body = "{\"username\":\"twc-admin\",\"password\":\"Admin@123\"}";

        mvc.perform(post("/api/v2/auth/login").contentType(APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v2/auth/login").contentType(APPLICATION_JSON).content(body)).andExpect(status().isLocked());
    }

    @Test
    void refreshWithoutCookieIs401() throws Exception {
        mvc.perform(post("/api/v2/auth/refresh"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("REFRESH_TOKEN_MISSING"));
        verify(authService, never()).refresh(any(), any(), any());
    }

    @Test
    void refreshDecodesTheCookieAndRotatesIt() throws Exception {
        when(authService.refresh(eq("refresh.jwt+/="), any(), any())).thenReturn(result());

        mvc.perform(post("/api/v2/auth/refresh")
                        .cookie(new Cookie("refreshToken", URLEncoder.encode("refresh.jwt+/=", StandardCharsets.UTF_8))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("twc-admin"))
                .andExpect(header().string("Set-Cookie", containsString("refreshToken=")));
    }

    @Test
    void logoutWorksWithoutAnAccessTokenAndClearsTheCookie() throws Exception {
        // Regression: logout required a valid access token, so an expired session could never log out.
        mvc.perform(post("/api/v2/auth/logout")
                        .cookie(new Cookie("refreshToken", URLEncoder.encode("rt", StandardCharsets.UTF_8))))
                .andExpect(status().isOk())
                .andExpect(header().string("Set-Cookie", containsString("Max-Age=0")));
        verify(authService).logout(eq(null), eq("rt"));
    }

    @Test
    void logoutForwardsTheBearerToken() throws Exception {
        mvc.perform(post("/api/v2/auth/logout").header("Authorization", "Bearer abc")).andExpect(status().isOk());
        verify(authService).logout(eq("abc"), eq(null));
    }

    @Test
    void changePasswordUsesTheAuthenticatedUsername() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("twc-admin", null, AuthorityUtils.createAuthorityList("ROLE_ADMIN")));

        mvc.perform(patch("/api/v2/auth/change-password").contentType(APPLICATION_JSON)
                        .content("{\"currentPassword\":\"Admin@123\",\"newPassword\":\"Newpass@456\",\"confirmNewPassword\":\"Newpass@456\"}"))
                .andExpect(status().isOk());

        verify(authService).changePassword(any(), eq("twc-admin"));
    }

    @Test
    void forgotPasswordAlwaysAnswersTheSameWay() throws Exception {
        mvc.perform(post("/api/v2/auth/forgot-password").contentType(APPLICATION_JSON).content("{\"username\":\"ghost\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("If the account exists, the administrator has been notified"));
    }

    @Test
    void resetPassword() throws Exception {
        mvc.perform(post("/api/v2/auth/reset-password").contentType(APPLICATION_JSON)
                        .content("{\"token\":\"t\",\"newPassword\":\"Newpass@456\",\"confirmNewPassword\":\"Newpass@456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Password updated successfully"));
        verify(authService).resetPassword(any());
    }
}
