package com.vietfriendly.security;

import com.vietfriendly.service.RateLimitService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Unified sliding-window API rate-limit interceptor for sensitive high-frequency endpoints:
 * - POST /api/auth/register        -> 10 req / hour per IP
 * - POST /api/auth/login           -> 40 req / 5 min per IP (paired with 5-fail/15m per-account lockout in AuthService)
 * - POST /api/chat/translate       -> 30 req / min per authenticated user (LLM cost guard)
 * - POST /api/media/verify-face-selfie -> 10 req / 10 min per authenticated user
 * - POST /api/otp/**               -> 15 req / 10 min per IP
 */
@Component
public class ApiRateLimitInterceptor implements HandlerInterceptor {

    private record Rule(String scope, boolean perUser, int limit, int windowSec, String code, String message) {}

    private final RateLimitService rateLimitService;

    public ApiRateLimitInterceptor(RateLimitService rateLimitService) {
        this.rateLimitService = rateLimitService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String path = request.getRequestURI();
        Rule rule = matchRule(path);
        if (rule == null) {
            return true;
        }

        String subject = rule.perUser() ? resolveUserOrIp(request) : resolveClientIp(request);
        RateLimitService.RateLimitDecision decision = rateLimitService.evaluateSlidingWindow(
                rule.scope(), subject, rule.limit(), rule.windowSec());

        response.setHeader("X-RateLimit-Limit", String.valueOf(decision.limit()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(decision.remaining()));

        if (!decision.allowed()) {
            response.setStatus(429);
            response.setHeader("Retry-After", String.valueOf(decision.retryAfterSec()));
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write(
                    "{\"code\":\"" + rule.code() + "\",\"message\":\"" + rule.message()
                            + "\",\"retryAfterSec\":" + decision.retryAfterSec() + "}");
            return false;
        }
        return true;
    }

    private static Rule matchRule(String path) {
        if (path == null) return null;
        if ("/api/auth/register".equals(path)) {
            return new Rule("register_ip", false, 10, 3600, "REGISTER_RATE_LIMITED", "注册过于频繁，请稍后再试");
        }
        if ("/api/auth/login".equals(path)) {
            return new Rule("login_ip", false, 40, 300, "LOGIN_RATE_LIMITED", "登录请求过于频繁，请稍后再试");
        }
        if ("/api/chat/translate".equals(path)) {
            return new Rule("translate_user", true, 30, 60, "TRANSLATE_RATE_LIMITED", "翻译请求过于频繁，请稍后再试");
        }
        if ("/api/media/verify-face-selfie".equals(path)) {
            return new Rule("selfie_user", true, 10, 600, "SELFIE_RATE_LIMITED", "自拍认证提交过于频繁，请稍后再试");
        }
        if (path.startsWith("/api/otp/")) {
            return new Rule("phone_otp_ip", false, 15, 600, "OTP_RATE_LIMITED", "手机验证码请求过于频繁，请稍后再试");
        }
        return null;
    }

    private static String resolveUserOrIp(HttpServletRequest req) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthUserPrincipal principal && principal.userId() != null) {
            return "u:" + principal.userId();
        }
        return "ip:" + resolveClientIp(req);
    }

    private static String resolveClientIp(HttpServletRequest req) {
        if (req == null) return "unknown";
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        String realIp = req.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        return req.getRemoteAddr() != null ? req.getRemoteAddr() : "unknown";
    }
}
