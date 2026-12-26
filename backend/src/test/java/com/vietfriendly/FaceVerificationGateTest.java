package com.vietfriendly;

import com.vietfriendly.entity.User;
import com.vietfriendly.entity.UserProfile;
import com.vietfriendly.repository.UserProfileRepository;
import com.vietfriendly.repository.UserRepository;
import com.vietfriendly.security.AuthUserPrincipal;
import com.vietfriendly.security.FaceVerificationGateFilter;
import com.vietfriendly.service.RedisCooldownAndPresenceService;
import com.vietfriendly.service.SystemRuleService;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class FaceVerificationGateTest {

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private void authenticate(Long id, String role) {
        var principal = new AuthUserPrincipal(id, "u" + id + "@demo.com", role);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }

    private User userCreatedHoursAgo(long hoursAgo) {
        User u = new User();
        u.setCreatedAt(LocalDateTime.now().minusHours(hoursAgo));
        return u;
    }

    @Test
    void allowsUnverifiedMemberWithinGracePeriodAndBlocksOnceExpired() throws Exception {
        var rules = mock(SystemRuleService.class);
        var profiles = mock(UserProfileRepository.class);
        var users = mock(UserRepository.class);
        var redis = mock(RedisCooldownAndPresenceService.class);
        when(rules.isFaceVerificationRequired()).thenReturn(true);
        when(rules.getFaceVerificationGraceHours()).thenReturn(24);
        UserProfile unverified = new UserProfile();
        unverified.setFaceVerified(false);
        when(profiles.findById(10L)).thenReturn(Optional.of(unverified));
        when(profiles.findById(11L)).thenReturn(Optional.of(unverified));

        // User #10 registered 2 hours ago -> still within 24h grace period
        when(users.findById(10L)).thenReturn(Optional.of(userCreatedHoursAgo(2)));
        // User #11 registered 30 hours ago -> past 24h grace period
        when(users.findById(11L)).thenReturn(Optional.of(userCreatedHoursAgo(30)));

        var filter = new FaceVerificationGateFilter(rules, profiles, users, redis);

        // Within grace period: browse/chat allowed
        authenticate(10L, "USER");
        var graceReq = new MockHttpServletRequest("GET", "/api/members/browse");
        var graceRes = new MockHttpServletResponse();
        FilterChain graceChain = mock(FilterChain.class);
        filter.doFilter(graceReq, graceRes, graceChain);
        assertThat(graceRes.getStatus()).isEqualTo(200);
        verify(graceChain, times(1)).doFilter(graceReq, graceRes);

        // Past grace period: blocked with 403 FACE_VERIFICATION_REQUIRED
        authenticate(11L, "USER");
        var blockedReq = new MockHttpServletRequest("GET", "/api/members/browse");
        var blockedRes = new MockHttpServletResponse();
        FilterChain blockedChain = mock(FilterChain.class);
        filter.doFilter(blockedReq, blockedRes, blockedChain);
        assertThat(blockedRes.getStatus()).isEqualTo(403);
        assertThat(blockedRes.getContentAsString()).contains("FACE_VERIFICATION_REQUIRED");
        assertThat(blockedRes.getContentAsString()).contains("24 小时");
        verify(blockedChain, never()).doFilter(any(), any());

        // Even when expired, auth/profile/otp/media endpoints remain accessible so user can verify
        for (String allowed : List.of("/api/auth/me", "/api/profile", "/api/otp/phone/send", "/api/media/verify-face-selfie")) {
            var okReq = new MockHttpServletRequest("POST", allowed);
            var okRes = new MockHttpServletResponse();
            FilterChain okChain = mock(FilterChain.class);
            filter.doFilter(okReq, okRes, okChain);
            assertThat(okRes.getStatus()).isEqualTo(200);
            verify(okChain, times(1)).doFilter(okReq, okRes);
        }
    }

    @Test
    void zeroGraceHoursBlocksImmediatelyWithoutDatabaseUserLookup() throws Exception {
        var rules = mock(SystemRuleService.class);
        var profiles = mock(UserProfileRepository.class);
        var users = mock(UserRepository.class);
        var redis = mock(RedisCooldownAndPresenceService.class);
        when(rules.isFaceVerificationRequired()).thenReturn(true);
        when(rules.getFaceVerificationGraceHours()).thenReturn(0);
        when(redis.getCachedFaceVerified(12L)).thenReturn(false);

        var filter = new FaceVerificationGateFilter(rules, profiles, users, redis);
        authenticate(12L, "USER");

        var req = new MockHttpServletRequest("GET", "/api/members/play-deck");
        var res = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);
        filter.doFilter(req, res, chain);
        assertThat(res.getStatus()).isEqualTo(403);
        assertThat(res.getContentAsString()).contains("FACE_VERIFICATION_REQUIRED");
        verify(chain, never()).doFilter(any(), any());
        verify(users, never()).findById(any());
    }

    @Test
    void allowsVerifiedMemberAdminGuestAndWhenRuleDisabled() throws Exception {
        var rules = mock(SystemRuleService.class);
        var profiles = mock(UserProfileRepository.class);
        var users = mock(UserRepository.class);
        var redis = mock(RedisCooldownAndPresenceService.class);
        var filter = new FaceVerificationGateFilter(rules, profiles, users, redis);

        // Guest browsing allowed
        var guestReq = new MockHttpServletRequest("GET", "/api/members/browse");
        var guestRes = new MockHttpServletResponse();
        FilterChain guestChain = mock(FilterChain.class);
        filter.doFilter(guestReq, guestRes, guestChain);
        verify(guestChain, times(1)).doFilter(guestReq, guestRes);

        // Verified member allowed even when grace hours = 0
        when(rules.isFaceVerificationRequired()).thenReturn(true);
        when(rules.getFaceVerificationGraceHours()).thenReturn(0);
        when(redis.getCachedFaceVerified(20L)).thenReturn(true);
        authenticate(20L, "USER");
        var verifiedReq = new MockHttpServletRequest("POST", "/api/chat/messages");
        var verifiedRes = new MockHttpServletResponse();
        FilterChain verifiedChain = mock(FilterChain.class);
        filter.doFilter(verifiedReq, verifiedRes, verifiedChain);
        verify(verifiedChain, times(1)).doFilter(verifiedReq, verifiedRes);

        // Admin always allowed
        authenticate(1L, "ADMIN");
        var adminReq = new MockHttpServletRequest("GET", "/api/members/browse");
        var adminRes = new MockHttpServletResponse();
        FilterChain adminChain = mock(FilterChain.class);
        filter.doFilter(adminReq, adminRes, adminChain);
        verify(adminChain, times(1)).doFilter(adminReq, adminRes);

        // Unverified member allowed when admin disables rule
        when(rules.isFaceVerificationRequired()).thenReturn(false);
        when(redis.getCachedFaceVerified(30L)).thenReturn(false);
        authenticate(30L, "USER");
        var offReq = new MockHttpServletRequest("GET", "/api/chat/conversations");
        var offRes = new MockHttpServletResponse();
        FilterChain offChain = mock(FilterChain.class);
        filter.doFilter(offReq, offRes, offChain);
        verify(offChain, times(1)).doFilter(offReq, offRes);
    }
}
