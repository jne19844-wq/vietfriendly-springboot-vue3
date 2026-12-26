package com.vietfriendly.controller;

import com.vietfriendly.dto.AuthDtos;
import com.vietfriendly.security.AuthUserPrincipal;
import com.vietfriendly.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @GetMapping("/api/health")
    public Map<String, Object> health() {
        return Map.of("status", "UP", "service", "vietfriendly-springboot-api", "stack", "Spring Boot 3 + MySQL 8 + Redis 7");
    }

    @PostMapping("/api/auth/register")
    public AuthDtos.AuthResponse register(@Valid @RequestBody AuthDtos.RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/api/auth/login")
    public AuthDtos.AuthResponse login(@Valid @RequestBody AuthDtos.LoginRequest request) {
        return authService.login(request);
    }

    @PostMapping("/api/auth/logout")
    public Map<String, Object> logout(@AuthenticationPrincipal AuthUserPrincipal principal) {
        if (principal != null) {
            authService.logout(principal.userId());
        }
        return Map.of("loggedOut", true);
    }

    @PutMapping("/api/auth/password")
    public void changePassword(@AuthenticationPrincipal AuthUserPrincipal principal,
                               @Valid @RequestBody AuthDtos.PasswordChangeRequest request) {
        authService.changePassword(principal.userId(), request);
    }

    @GetMapping("/api/auth/me")
    public AuthDtos.OwnUserDto me(@AuthenticationPrincipal AuthUserPrincipal principal) {
        return authService.getCurrentUser(principal.userId());
    }
}
