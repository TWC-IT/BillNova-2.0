package com.thewizecompany.billnova.security;

import com.thewizecompany.billnova.config.AppProperties;
import com.thewizecompany.billnova.support.TestData;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtUtilTest {

    private AppProperties props;
    private JwtUtil jwtUtil;
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        props = TestData.props();
        jwtUtil = new JwtUtil(props);
    }

    @Test
    void accessTokenRoundTrip() {
        String token = jwtUtil.generateAccessToken(userId, "twc-admin", "ADMIN");

        Claims claims = jwtUtil.validateAccessToken(token);

        assertThat(claims.getSubject()).isEqualTo(userId.toString());
        assertThat(jwtUtil.extractUsername(claims)).isEqualTo("twc-admin");
        assertThat(jwtUtil.extractRole(claims)).isEqualTo("ADMIN");
    }

    @Test
    void everyTokenHasAUniqueId() {
        Claims a = jwtUtil.validateAccessToken(jwtUtil.generateAccessToken(userId, "u", "ADMIN"));
        Claims b = jwtUtil.validateAccessToken(jwtUtil.generateAccessToken(userId, "u", "ADMIN"));
        assertThat(a.getId()).isNotEqualTo(b.getId());
    }

    @Test
    void tamperedTokenIsRejected() {
        String token = jwtUtil.generateAccessToken(userId, "u", "ADMIN");
        String tampered = token.substring(0, token.length() - 2) + (token.endsWith("AA") ? "BB" : "AA");
        assertThatThrownBy(() -> jwtUtil.validateAccessToken(tampered)).isInstanceOf(JwtException.class);
    }

    @Test
    void garbageIsRejected() {
        assertThatThrownBy(() -> jwtUtil.validateAccessToken("not-a-jwt")).isInstanceOf(JwtException.class);
    }

    @Test
    void expiredTokenIsRejected() throws InterruptedException {
        props.getSecurity().getJwt().setAccessTokenExpiryMs(1L);
        String token = jwtUtil.generateAccessToken(userId, "u", "ADMIN");
        Thread.sleep(25);
        assertThatThrownBy(() -> jwtUtil.validateAccessToken(token)).isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void refreshTokenRoundTripAndKeysAreSeparate() {
        String refresh = jwtUtil.generateRefreshToken(userId);
        String access = jwtUtil.generateAccessToken(userId, "u", "ADMIN");

        assertThat(jwtUtil.validateRefreshToken(refresh).getSubject()).isEqualTo(userId.toString());
        assertThatThrownBy(() -> jwtUtil.validateAccessToken(refresh)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> jwtUtil.validateRefreshToken(access)).isInstanceOf(JwtException.class);
    }

    @Test
    void resetTokenCarriesFingerprintAndValidatesAsResetToken() {
        String token = jwtUtil.generateForgotPasswordToken(userId, "fp-123");

        Claims claims = jwtUtil.validateForgotPasswordToken(token);

        assertThat(claims.getSubject()).isEqualTo(userId.toString());
        assertThat(jwtUtil.extractPasswordFingerprint(claims)).isEqualTo("fp-123");
    }

    @Test
    void resetTokenCanNotBeUsedAsAccessToken() {
        // Security regression: it is signed with the access key and used to authenticate as "ROLE_null".
        String resetToken = jwtUtil.generateForgotPasswordToken(userId, "fp");
        assertThatThrownBy(() -> jwtUtil.validateAccessToken(resetToken))
                .isInstanceOf(JwtException.class)
                .hasMessageContaining("not an access token");
    }

    @Test
    void accessTokenCanNotBeUsedToResetAPassword() {
        // Security regression: any stolen access token could reset the owner's password.
        String access = jwtUtil.generateAccessToken(userId, "u", "ADMIN");
        assertThatThrownBy(() -> jwtUtil.validateForgotPasswordToken(access))
                .isInstanceOf(JwtException.class)
                .hasMessageContaining("not a password reset token");
    }

    @Test
    void remainingValidityIsPositiveAndBounded() {
        Claims claims = jwtUtil.validateAccessToken(jwtUtil.generateAccessToken(userId, "u", "ADMIN"));
        assertThat(jwtUtil.getRemainingValidityMs(claims)).isBetween(1L, 900_000L);
    }
}
