package com.thewizecompany.billnova.entity;

import com.thewizecompany.billnova.support.TestData;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class UsersTest {

    @Test
    void fullNameJoinsFirstAndLastName() {
        assertThat(TestData.user("a", true).getFullName()).isEqualTo("System Admin");
    }

    @Test
    void accountIsNotLockedByDefault() {
        assertThat(TestData.user("a", true).isAccountLocked()).isFalse();
    }

    @Test
    void locksAfterMaxFailedAttempts() {
        Users user = TestData.user("a", true);
        user.recordFailedLogin(3, Duration.ofMinutes(30));
        user.recordFailedLogin(3, Duration.ofMinutes(30));
        assertThat(user.isAccountLocked()).isFalse();

        user.recordFailedLogin(3, Duration.ofMinutes(30));

        assertThat(user.getFailedLoginAttempts()).isEqualTo(3);
        assertThat(user.isAccountLocked()).isTrue();
        assertThat(user.getAccountLockedUntil()).isAfter(Instant.now().plus(Duration.ofMinutes(29)));
    }

    @Test
    void expiredLockResetsCounterBeforeCountingTheNewFailure() {
        Users user = TestData.user("a", true);
        user.setFailedLoginAttempts(5);
        user.setAccountLockedUntil(Instant.now().minusSeconds(60));

        user.recordFailedLogin(5, Duration.ofMinutes(30));

        assertThat(user.getFailedLoginAttempts()).isEqualTo(1);
        assertThat(user.isAccountLocked()).isFalse();
    }

    @Test
    void successfulLoginClearsFailuresAndLockAndStampsLastLogin() {
        Users user = TestData.user("a", true);
        user.setFailedLoginAttempts(4);
        user.setAccountLockedUntil(Instant.now().plusSeconds(600));

        user.recordSuccessfulLogin();

        assertThat(user.getFailedLoginAttempts()).isZero();
        assertThat(user.getAccountLockedUntil()).isNull();
        assertThat(user.isAccountLocked()).isFalse();
        assertThat(user.getLastLoginAt()).isNotNull();
    }
}
