package com.vietfriendly.security;

import com.vietfriendly.entity.User;
import com.vietfriendly.repository.UserRepository;
import com.vietfriendly.service.RedisCooldownAndPresenceService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider jwtTokenProvider;
    private final UserRepository userRepository;
    private final RedisCooldownAndPresenceService redisService;

    public JwtAuthenticationFilter(
            JwtTokenProvider jwtTokenProvider,
            UserRepository userRepository,
            RedisCooldownAndPresenceService redisService) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.userRepository = userRepository;
        this.redisService = redisService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7);
            AuthUserPrincipal principal = jwtTokenProvider.parseToken(token);
            if (principal != null) {
                Long uid = principal.userId();
                var cached = redisService.getCachedAuthUser(uid);
                String status;
                String role;
                int expectedTokenVersion;
                if (cached != null) {
                    status = cached.status();
                    role = cached.role();
                    expectedTokenVersion = cached.tokenVersion();
                } else {
                    Optional<User> optUser = userRepository.findById(uid);
                    if (optUser.isEmpty()) {
                        filterChain.doFilter(request, response);
                        return;
                    }
                    User user = optUser.get();
                    status = user.getStatus();
                    role = user.getRole();
                    expectedTokenVersion = user.getTokenVersion();
                    long createdMs = user.getCreatedAt() != null
                            ? user.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                            : 0L;
                    redisService.cacheAuthUser(uid, status, role, expectedTokenVersion, createdMs);
                }
                if ("ACTIVE".equalsIgnoreCase(status) && principal.tokenVersion() == expectedTokenVersion) {
                    redisService.markUserOnline(uid);
                    if (redisService.shouldSyncLastOnlineDb(uid)) {
                        LocalDateTime now = LocalDateTime.now();
                        userRepository.updateLastOnline(uid, now, now.minusMinutes(2));
                    }
                    var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + role.toUpperCase()));
                    var auth = new UsernamePasswordAuthenticationToken(principal, null, authorities);
                    SecurityContextHolder.getContext().setAuthentication(auth);
                }
            }
        }
        filterChain.doFilter(request, response);
    }
}
