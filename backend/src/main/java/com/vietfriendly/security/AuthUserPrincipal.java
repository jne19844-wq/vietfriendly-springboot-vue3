package com.vietfriendly.security;

public record AuthUserPrincipal(
    Long userId,
    String email,
    String role,
    int tokenVersion
) {
    public AuthUserPrincipal(Long userId, String email, String role) {
        this(userId, email, role, 0);
    }
}
