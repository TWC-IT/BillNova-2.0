package com.thewizecompany.billnova.service;

import com.thewizecompany.billnova.config.AppProperties;
import com.thewizecompany.billnova.dto.AuthResult;
import com.thewizecompany.billnova.dto.ChangePasswordRequest;
import com.thewizecompany.billnova.dto.ForgotPasswordRequest;
import com.thewizecompany.billnova.dto.LoginRequest;
import com.thewizecompany.billnova.dto.ResetPasswordRequest;
import com.thewizecompany.billnova.entity.RefreshToken;
import com.thewizecompany.billnova.entity.Users;
import com.thewizecompany.billnova.exception.BusinessException;
import com.thewizecompany.billnova.exception.ResourceNotFoundException;
import com.thewizecompany.billnova.repository.RefreshTokenRepository;
import com.thewizecompany.billnova.repository.UserRepository;
import com.thewizecompany.billnova.security.JwtUtil;
import com.thewizecompany.billnova.support.TestData;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthServiceTest {

    @Mock AuthenticationManager authenticationManager;
    @Mock UserRepository userRepository;
    @Mock RefreshTokenRepository refreshTokenRepository;
    @Mock JavaMailSender mailSender;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);
    private AppProperties props;
    private JwtUtil jwtUtil;
    private AuthService service;
    private Users user;

    @BeforeEach
    void setUp() {
        props = TestData.props();
        props.getSecurity().getRateLimit().setMaxLoginAttempts(3);
        jwtUtil = new JwtUtil(props);
        service = new AuthService(authenticationManager, userRepository, refreshTokenRepository,
                jwtUtil, props, passwordEncoder, mailSender);

        user = TestData.user("twc-admin", true);
        user.setPasswordHash(passwordEncoder.encode("OldPass@123"));
        when(userRepository.findByUsernameAndIsDeletedFalse("twc-admin")).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.findByIdAndIsDeletedFalse(user.getId())).thenReturn(Optional.of(user));
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(i -> i.getArgument(0));
        when(refreshTokenRepository.saveAndFlush(any(RefreshToken.class))).thenAnswer(i -> i.getArgument(0));
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
    }

    private LoginRequest login(String username) {
        LoginRequest r = new LoginRequest();
        r.setUsername(username);
        r.setPassword("whatever");
        return r;
    }

    private static String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private String fingerprint(Users u) throws Exception {
        return sha256(u.getPasswordHash()).substring(0, 32);
    }

    // ---------------------------------------------------------------- login

    @Test
    void loginSuccessIssuesTokensStoresHashedRefreshTokenAndResetsFailures() {
        user.setFailedLoginAttempts(2);

        AuthResult result = service.login(login("  TWC-Admin "), "1.2.3.4", "JUnit");

        assertThat(result.getUsername()).isEqualTo("twc-admin");
        assertThat(result.getFullName()).isEqualTo("System Admin");
        assertThat(jwtUtil.validateAccessToken(result.getAccessToken()).getSubject()).isEqualTo(user.getId().toString());

        ArgumentCaptor<RefreshToken> stored = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).save(stored.capture());
        assertThat(stored.getValue().getTokenHash()).isNotEqualTo(result.getRefreshToken()).hasSize(64);
        assertThat(stored.getValue().getIpAddress()).isEqualTo("1.2.3.4");

        // Regression: the reset used to happen on a detached entity and was never written.
        assertThat(user.getFailedLoginAttempts()).isZero();
        verify(userRepository).save(user);
    }

    @Test
    void wrongPasswordPersistsTheFailedAttempt() {
        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("bad"));

        assertThatThrownBy(() -> service.login(login("twc-admin"), "ip", "ua"))
                .isInstanceOf(BadCredentialsException.class);

        // Regression: nothing was saved, so accounts could never lock.
        assertThat(user.getFailedLoginAttempts()).isEqualTo(1);
        verify(userRepository).save(user);
    }

    @Test
    void accountLocksAfterConfiguredNumberOfFailures() {
        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("bad"));

        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> service.login(login("twc-admin"), "ip", "ua"))
                    .isInstanceOf(BadCredentialsException.class);
        }

        assertThat(user.isAccountLocked()).isTrue();
    }

    @Test
    void unknownUserGetsSameErrorAndNothingIsSaved() {
        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("bad"));
        when(userRepository.findByUsernameAndIsDeletedFalse("ghost")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.login(login("ghost"), "ip", "ua"))
                .isInstanceOf(BadCredentialsException.class).hasMessage("Invalid credentials");
        verify(userRepository, never()).save(any());
    }

    @Test
    void lockedAccountIsReportedAndDoesNotExtendTheLock() {
        when(authenticationManager.authenticate(any())).thenThrow(new LockedException("locked"));

        assertThatThrownBy(() -> service.login(login("twc-admin"), "ip", "ua"))
                .isInstanceOf(LockedException.class);
        verify(userRepository, never()).save(any());
    }

    @Test
    void disabledAccountMessageIsWellFormed() {
        when(authenticationManager.authenticate(any())).thenThrow(new DisabledException("off"));

        assertThatThrownBy(() -> service.login(login("twc-admin"), "ip", "ua"))
                .isInstanceOf(DisabledException.class)
                .hasMessageContaining("(itsupport@thewizecompany.com)");
    }

    // ---------------------------------------------------------------- refresh / logout

    private RefreshToken storedFor(String raw, Instant expiry) throws Exception {
        RefreshToken token = RefreshToken.builder().userId(user.getId()).tokenHash(sha256(raw)).expiry(expiry).build();
        when(refreshTokenRepository.findByTokenHashAndIsRevokedFalseAndIsDeletedFalse(sha256(raw)))
                .thenReturn(Optional.of(token));
        return token;
    }

    @Test
    void refreshRotatesTokenAndReturnsUsername() throws Exception {
        String raw = jwtUtil.generateRefreshToken(user.getId());
        RefreshToken old = storedFor(raw, Instant.now().plusSeconds(600));

        AuthResult result = service.refresh(raw, "ip", "ua");

        assertThat(old.getIsRevoked()).isTrue();
        assertThat(result.getRefreshToken()).isNotEqualTo(raw);
        // Regression: username was missing from refreshed sessions.
        assertThat(result.getUsername()).isEqualTo("twc-admin");
        verify(refreshTokenRepository).saveAndFlush(any(RefreshToken.class));
    }

    @Test
    void refreshRejectsGarbageToken() {
        assertThatThrownBy(() -> service.refresh("garbage", "ip", "ua")).isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void refreshRejectsUnknownOrRevokedToken() {
        String raw = jwtUtil.generateRefreshToken(user.getId());
        when(refreshTokenRepository.findByTokenHashAndIsRevokedFalseAndIsDeletedFalse(anyString())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.refresh(raw, "ip", "ua")).isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void refreshRejectsAndRevokesExpiredStoredToken() throws Exception {
        String raw = jwtUtil.generateRefreshToken(user.getId());
        RefreshToken old = storedFor(raw, Instant.now().minusSeconds(5));

        assertThatThrownBy(() -> service.refresh(raw, "ip", "ua")).isInstanceOf(BadCredentialsException.class);
        assertThat(old.getIsRevoked()).isTrue();
    }

    @Test
    void refreshRejectsDeactivatedUser() throws Exception {
        String raw = jwtUtil.generateRefreshToken(user.getId());
        storedFor(raw, Instant.now().plusSeconds(600));
        user.setActive(false);

        assertThatThrownBy(() -> service.refresh(raw, "ip", "ua")).isInstanceOf(DisabledException.class);
    }

    @Test
    void logoutRevokesTheRefreshToken() throws Exception {
        String raw = jwtUtil.generateRefreshToken(user.getId());
        RefreshToken stored = storedFor(raw, Instant.now().plusSeconds(600));

        service.logout(null, raw);

        assertThat(stored.getIsRevoked()).isTrue();
        verify(refreshTokenRepository).save(stored);
    }

    @Test
    void logoutWithoutAnyTokenIsHarmless() {
        service.logout(null, null);
        verify(refreshTokenRepository, never()).save(any());
    }

    // ---------------------------------------------------------------- change password

    private ChangePasswordRequest change(String current, String next, String confirm) {
        ChangePasswordRequest r = new ChangePasswordRequest();
        r.setCurrentPassword(current);
        r.setNewPassword(next);
        r.setConfirmNewPassword(confirm);
        return r;
    }

    @Test
    void changePasswordSuccessRevokesAllSessions() {
        service.changePassword(change("OldPass@123", "NewPass@456", "NewPass@456"), "twc-admin");

        assertThat(passwordEncoder.matches("NewPass@456", user.getPasswordHash())).isTrue();
        verify(refreshTokenRepository).revokeAllForUser(user.getId());
    }

    @Test
    void changePasswordRejectsMismatchSamePasswordAndWrongCurrent() {
        assertThatThrownBy(() -> service.changePassword(change("OldPass@123", "NewPass@456", "Other@456"), "twc-admin"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.changePassword(change("OldPass@123", "OldPass@123", "OldPass@123"), "twc-admin"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.changePassword(change("Wrong@123", "NewPass@456", "NewPass@456"), "twc-admin"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("incorrect");
        verify(refreshTokenRepository, never()).revokeAllForUser(any());
    }

    @Test
    void changePasswordForUnknownUserIs404() {
        when(userRepository.findByUsernameAndIsDeletedFalse("ghost")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.changePassword(change("a", "b", "b"), "ghost"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ---------------------------------------------------------------- forgot / reset password

    private ForgotPasswordRequest forgot(String username) {
        ForgotPasswordRequest r = new ForgotPasswordRequest();
        r.setUsername(username);
        return r;
    }

    @Test
    void forgotPasswordForKnownUserNotifiesAdmin() {
        service.forgotPassword(forgot("TWC-Admin"));
        verify(mailSender).send(any(MimeMessage.class));
    }

    @Test
    void forgotPasswordForUnknownUserDoesNotRevealThatAndSendsNothing() {
        when(userRepository.findByUsernameAndIsDeletedFalse("ghost")).thenReturn(Optional.empty());

        service.forgotPassword(forgot("ghost"));   // must not throw (user enumeration)

        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void forgotPasswordForInactiveUserSendsNothing() {
        user.setActive(false);
        service.forgotPassword(forgot("twc-admin"));
        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    private ResetPasswordRequest reset(String token, String next, String confirm) {
        ResetPasswordRequest r = new ResetPasswordRequest();
        r.setToken(token);
        r.setNewPassword(next);
        r.setConfirmNewPassword(confirm);
        return r;
    }

    @Test
    void resetPasswordWithValidTokenChangesPasswordClearsLockAndKillsSessions() throws Exception {
        user.setFailedLoginAttempts(5);
        user.setAccountLockedUntil(Instant.now().plusSeconds(900));
        String token = jwtUtil.generateForgotPasswordToken(user.getId(), fingerprint(user));

        service.resetPassword(reset(token, "Fresh@12345", "Fresh@12345"));

        assertThat(passwordEncoder.matches("Fresh@12345", user.getPasswordHash())).isTrue();
        assertThat(user.getFailedLoginAttempts()).isZero();
        assertThat(user.isAccountLocked()).isFalse();
        verify(refreshTokenRepository).revokeAllForUser(user.getId());
    }

    @Test
    void resetTokenIsSingleUse() throws Exception {
        String token = jwtUtil.generateForgotPasswordToken(user.getId(), fingerprint(user));

        service.resetPassword(reset(token, "Fresh@12345", "Fresh@12345"));

        // The password hash changed, so the fingerprint embedded in the token no longer matches.
        assertThatThrownBy(() -> service.resetPassword(reset(token, "Another@12345", "Another@12345")))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void accessTokenCannotBeUsedToResetPassword() {
        String accessToken = jwtUtil.generateAccessToken(user.getId(), "twc-admin", "ADMIN");
        assertThatThrownBy(() -> service.resetPassword(reset(accessToken, "Fresh@12345", "Fresh@12345")))
                .isInstanceOf(BusinessException.class);
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void resetPasswordRejectsGarbageAndMismatch() throws Exception {
        assertThatThrownBy(() -> service.resetPassword(reset("garbage", "Fresh@12345", "Fresh@12345")))
                .isInstanceOf(BusinessException.class);
        String token = jwtUtil.generateForgotPasswordToken(user.getId(), fingerprint(user));
        assertThatThrownBy(() -> service.resetPassword(reset(token, "Fresh@12345", "Nope@12345")))
                .isInstanceOf(BusinessException.class).hasMessageContaining("Mismatch");
    }

    @Test
    void resetPasswordRejectsInactiveUser() throws Exception {
        String token = jwtUtil.generateForgotPasswordToken(user.getId(), fingerprint(user));
        user.setActive(false);
        assertThatThrownBy(() -> service.resetPassword(reset(token, "Fresh@12345", "Fresh@12345")))
                .isInstanceOf(BusinessException.class);
    }
}
