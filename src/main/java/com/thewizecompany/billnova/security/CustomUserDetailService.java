package com.thewizecompany.billnova.security;


import com.thewizecompany.billnova.entity.Users;
import com.thewizecompany.billnova.repository.UserRepository;
import org.jspecify.annotations.NullMarked;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class CustomUserDetailService implements UserDetailsService {

    private final UserRepository userRepository;

    @Override
    @NullMarked
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException{

        Users user = userRepository.findByUsernameAndIsDeletedFalse(
                username.toLowerCase(Locale.ROOT).trim()
        )
                .orElseThrow(() -> {
                    log.debug("User not found with username: {}", username);
                    return new UsernameNotFoundException("Invalid Credentials");
                });

        // Locked / disabled state is reported through the UserDetails flags below so that Spring's
        // pre-authentication checks raise LockedException / DisabledException (HTTP 423 / 403) instead of
        // the locked user being indistinguishable from a wrong password.

        return User.builder()
                .username(user.getUsername())
                .password(user.getPasswordHash())
                .authorities(List.of(
                        new SimpleGrantedAuthority(
                                "ROLE_" + user.getRole().name()
                        )
                ))
                .accountLocked(user.isAccountLocked())
                .disabled(!user.isActive())
                .build();
    }

}
