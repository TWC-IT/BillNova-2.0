package com.thewizecompany.billnova.security;


import com.thewizecompany.billnova.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

@Slf4j
@Component
public class JwtUtil {

    static final String CLAIM_PURPOSE = "purpose";
    static final String CLAIM_PASSWORD_FINGERPRINT = "pwd";
    static final String PURPOSE_PASSWORD_RESET = "password-reset";

    private final SecretKey accessTokenKey;
    private final SecretKey refreshTokenKey;
    private final AppProperties appProperties;

    public JwtUtil(AppProperties appProperties) {
        this.appProperties = appProperties;

        this.accessTokenKey = Keys.hmacShaKeyFor(
                appProperties.getSecurity()
                        .getJwt()
                        .getAccessTokenSecret()
                        .getBytes(StandardCharsets.UTF_8)
        );

        this.refreshTokenKey = Keys.hmacShaKeyFor(
                appProperties.getSecurity()
                        .getJwt()
                        .getRefreshTokenSecret()
                        .getBytes(StandardCharsets.UTF_8)
        );
    }

    public String generateAccessToken(
            UUID userId,
            String username,
            String role
    ) {

        long now = System.currentTimeMillis();

        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(userId.toString())
                .claim("username", username)
                .claim("role", role)
                .issuedAt(new Date(now))
                .expiration(new Date(
                        now + appProperties.getSecurity().getJwt()
                                .getAccessTokenExpiryMs()
                ))
                .signWith(accessTokenKey)
                .compact();
    }

    public String generateRefreshToken(UUID userId) {
        long now = System.currentTimeMillis();

        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(userId.toString())
                .issuedAt(new Date(now))
                .expiration(new Date(
                        now + appProperties.getSecurity().getJwt().getRefreshTokenExpiryMs()
                ))
                .signWith(refreshTokenKey)
                .compact();
    }

    /**
     * Password-reset token. It is signed with the access key, so it carries an explicit purpose claim
     * (rejected by {@link #validateAccessToken}) and a fingerprint of the current password hash, which makes
     * it single-use: as soon as the password changes, the token stops validating.
     */
    public String generateForgotPasswordToken(UUID userId, String passwordFingerprint){
        long now = System.currentTimeMillis();
        long fifteenMinutesInMillis = 15 * 60 * 1000;

        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(userId.toString())
                .claim(CLAIM_PURPOSE, PURPOSE_PASSWORD_RESET)
                .claim(CLAIM_PASSWORD_FINGERPRINT, passwordFingerprint)
                .issuedAt(new Date(now))
                .expiration(new Date(
                        now + fifteenMinutesInMillis
                ))
                .signWith(accessTokenKey)
                .compact();
    }

    /** Only genuine access tokens: a reset token (same signing key) must never authenticate API calls. */
    public Claims validateAccessToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(accessTokenKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        if (claims.get(CLAIM_PURPOSE) != null
                || claims.get("role", String.class) == null
                || claims.get("username", String.class) == null) {
            throw new JwtException("Token is not an access token");
        }
        return claims;
    }

    public Claims validateRefreshToken(String token) {
        return Jwts.parser()
                .verifyWith(refreshTokenKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public Claims validateForgotPasswordToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(accessTokenKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        if (!PURPOSE_PASSWORD_RESET.equals(claims.get(CLAIM_PURPOSE, String.class))) {
            throw new JwtException("Token is not a password reset token");
        }
        return claims;
    }

    public String extractPasswordFingerprint(Claims claims) {
        return claims.get(CLAIM_PASSWORD_FINGERPRINT, String.class);
    }

    public String extractUsername(Claims claims) {return claims.get("username", String.class);}

    public String extractRole(Claims claims) {return claims.get("role", String.class);}

    public long getRemainingValidityMs(Claims claims) {
        long expiry = claims.getExpiration().getTime();
        long now = System.currentTimeMillis();
        return Math.max(0, expiry - now);
    }
}
