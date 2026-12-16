package com.thewizecompany.billnova.security;

import com.thewizecompany.billnova.entity.Users;
import com.thewizecompany.billnova.repository.UserRepository;
import com.thewizecompany.billnova.support.TestData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CustomUserDetailServiceTest {

    @Mock
    UserRepository userRepository;
    @InjectMocks
    CustomUserDetailService service;

    @Test
    void loadsActiveUserWithRoleAuthority() {
        Users user = TestData.user("twc-admin", true);
        when(userRepository.findByUsernameAndIsDeletedFalse("twc-admin")).thenReturn(Optional.of(user));

        UserDetails details = service.loadUserByUsername("twc-admin");

        assertThat(details.getUsername()).isEqualTo("twc-admin");
        assertThat(details.getPassword()).isEqualTo(user.getPasswordHash());
        assertThat(details.isEnabled()).isTrue();
        assertThat(details.isAccountNonLocked()).isTrue();
        assertThat(details.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_ADMIN");
    }

    @Test
    void usernameIsTrimmedAndLowerCased() {
        when(userRepository.findByUsernameAndIsDeletedFalse("twc-admin"))
                .thenReturn(Optional.of(TestData.user("twc-admin", true)));

        assertThat(service.loadUserByUsername("  TWC-Admin ").getUsername()).isEqualTo("twc-admin");
    }

    @Test
    void unknownUserThrows() {
        when(userRepository.findByUsernameAndIsDeletedFalse("nobody")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.loadUserByUsername("nobody")).isInstanceOf(UsernameNotFoundException.class);
    }

    @Test
    void lockedUserIsReportedAsLockedNotAsMissing() {
        // Regression: a UsernameNotFoundException is turned into BadCredentials by Spring, hiding the lock.
        Users user = TestData.user("locked", true);
        user.setAccountLockedUntil(Instant.now().plusSeconds(600));
        when(userRepository.findByUsernameAndIsDeletedFalse("locked")).thenReturn(Optional.of(user));

        UserDetails details = service.loadUserByUsername("locked");

        assertThat(details.isAccountNonLocked()).isFalse();
    }

    @Test
    void inactiveUserIsDisabled() {
        when(userRepository.findByUsernameAndIsDeletedFalse("off"))
                .thenReturn(Optional.of(TestData.user("off", false)));

        assertThat(service.loadUserByUsername("off").isEnabled()).isFalse();
    }
}
