package com.vietfriendly.security;

import com.vietfriendly.entity.User;
import com.vietfriendly.entity.UserProfile;
import com.vietfriendly.repository.UserProfileRepository;
import com.vietfriendly.repository.UserRepository;
import com.vietfriendly.service.RedisCooldownAndPresenceService;
import com.vietfriendly.service.SystemRuleService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Server-side mandatory face verification gate with admin-configurable grace period.
 * When enabled in SystemRuleService, authenticated non-admin users who have not completed
 * live selfie verification within {@code faceVerificationGraceHours} after registration
 * can only access auth, profile, media upload/verification, billing, and public metadata endpoints.
 */
@Component
public class FaceVerificationGateFilter extends OncePerRequestFilter {

    private final SystemRuleService ruleService;
    private final UserProfileRepository profileRepository;
    private final UserRepository userRepository;
    private final RedisCooldownAndPresenceService redisService;

    public FaceVerificationGateFilter(
            SystemRuleService ruleService,
            UserProfileRepository profileRepository,
            UserRepository userRepository,
            RedisCooldownAndPresenceService redisService) {
        this.ruleService = ruleService;
        this.profileRepository = profileRepository;
        this.userRepository = userRepository;
        this.redisService = redisService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthUserPrincipal principal)) {
            filterChain.doFilter(request, response);
            return;
        }

        if ("ADMIN".equalsIgnoreCase(principal.role())) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = request.getRequestURI();
        if (isAllowedWithoutFaceVerification(path)) {
            filterChain.doFilter(request, response);
            return;
        }

        if (!ruleService.isFaceVerificationRequired()) {
            filterChain.doFilter(request, response);
            return;
        }

        if (isUserFaceVerified(principal.userId())) {
            filterChain.doFilter(request, response);
            return;
        }

        int graceHours = ruleService.getFaceVerificationGraceHours();
        if (graceHours > 0 && isWithinGracePeriod(principal.userId(), graceHours)) {
            filterChain.doFilter(request, response);
            return;
        }

        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/json;charset=UTF-8");
        String msg = graceHours > 0
                ? "已超过注册后 " + graceHours + " 小时真人认证期限，请先上传主照片并完成自拍认证后再继续使用"
                : "平台已开启强制真人认证，请先上传主照片并完成自拍认证后再继续使用";
        response.getWriter().write(
                "{\"code\":\"FACE_VERIFICATION_REQUIRED\",\"message\":\"" + msg + "\"}");
    }

    private boolean isWithinGracePeriod(Long userId, int graceHours) {
        var cached = redisService.getCachedAuthUser(userId);
        if (cached != null && cached.createdAtEpochMs() > 0L) {
            return System.currentTimeMillis() < cached.createdAtEpochMs() + graceHours * 3_600_000L;
        }
        User user = userRepository.findById(userId).orElse(null);
        if (user == null || user.getCreatedAt() == null) return false;
        long createdMs = user.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        redisService.cacheAuthUser(userId, user.getStatus(), user.getRole(), user.getTokenVersion(), createdMs);
        return System.currentTimeMillis() < createdMs + graceHours * 3_600_000L;
    }

    private boolean isUserFaceVerified(Long userId) {
        Boolean cached = redisService.getCachedFaceVerified(userId);
        if (cached != null) return cached;
        boolean verified = profileRepository.findById(userId)
                .map(UserProfile::isFaceVerified)
                .orElse(false);
        redisService.cacheFaceVerified(userId, verified);
        return verified;
    }

    static boolean isAllowedWithoutFaceVerification(String path) {
        if (path == null || !path.startsWith("/api/")) return true;
        return path.startsWith("/api/auth/")
                || path.startsWith("/api/profile")
                || path.startsWith("/api/otp/")
                || path.startsWith("/api/media/")
                || path.startsWith("/api/billing/")
                || path.startsWith("/api/health")
                || path.startsWith("/api/locale/")
                || path.startsWith("/api/announcements/")
                || path.startsWith("/api/webhooks/")
                || path.startsWith("/api/admin/");
    }
}
