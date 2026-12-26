package com.vietfriendly.controller;

import com.vietfriendly.dto.AuthDtos;
import com.vietfriendly.dto.ProfileAndBillingDtos;
import com.vietfriendly.exception.BusinessException;
import com.vietfriendly.security.AuthUserPrincipal;
import com.vietfriendly.service.BillingAndProfileService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class ProfileAndBillingController {

    private final BillingAndProfileService billingAndProfileService;
    private final boolean demoEndpointsEnabled;

    public ProfileAndBillingController(
            BillingAndProfileService billingAndProfileService,
            @Value("${app.security.demo-endpoints-enabled:true}") boolean demoEndpointsEnabled) {
        this.billingAndProfileService = billingAndProfileService;
        this.demoEndpointsEnabled = demoEndpointsEnabled;
    }

    @PutMapping("/profile")
    public AuthDtos.OwnUserDto updateProfile(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestBody ProfileAndBillingDtos.UpdateProfileRequest req) {
        return billingAndProfileService.updateProfile(principal.userId(), req);
    }

    @PutMapping("/profile/settings")
    public AuthDtos.OwnUserDto updateSettings(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @Valid @RequestBody ProfileAndBillingDtos.SettingsRequest request) {
        return billingAndProfileService.updateSettings(principal.userId(), request);
    }

    @PostMapping("/profile/cache/clear")
    public ResponseEntity<Void> clearBrowserCache() {
        // Limit the request to the HTTP cache. Keep cookies and storage, including the session.
        return ResponseEntity.noContent().header("Clear-Site-Data", "\"cache\"").build();
    }

    @PutMapping("/profile/nearby")
    public AuthDtos.OwnUserDto shareNearby(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @Valid @RequestBody ProfileAndBillingDtos.NearbyRequest request) {
        return billingAndProfileService.updateNearby(principal.userId(), request);
    }

    @DeleteMapping("/profile/nearby")
    public AuthDtos.OwnUserDto stopNearby(@AuthenticationPrincipal AuthUserPrincipal principal) {
        return billingAndProfileService.updateNearby(principal.userId(), null);
    }

    @PostMapping("/profile/photos")
    public AuthDtos.OwnUserDto addPhoto(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @Valid @RequestBody ProfileAndBillingDtos.AddPhotoRequest req) {
        return billingAndProfileService.addPhoto(principal.userId(), req);
    }

    @PutMapping("/profile/photos/{photoId}/primary")
    public AuthDtos.OwnUserDto setPrimaryPhoto(
            @PathVariable Long photoId,
            @AuthenticationPrincipal AuthUserPrincipal principal) {
        return billingAndProfileService.setPrimaryPhoto(principal.userId(), photoId);
    }

    @DeleteMapping("/profile/photos/{photoId}")
    public AuthDtos.OwnUserDto deletePhoto(
            @PathVariable Long photoId,
            @AuthenticationPrincipal AuthUserPrincipal principal) {
        return billingAndProfileService.deletePhoto(principal.userId(), photoId);
    }

    @PostMapping("/profile/verify-face")
    public ProfileAndBillingDtos.FaceVerifyResponse verifyFace(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestBody(required = false) ProfileAndBillingDtos.FaceVerifyRequest req) {
        requireDemoEnabled("生产环境已禁用模拟人脸核验接口，请使用摄像头实拍上传接口 /api/media/verify-face-selfie");
        return billingAndProfileService.verifyFaceLiveness(principal.userId(), req);
    }

    @PutMapping("/profile/stealth")
    public AuthDtos.OwnUserDto updateStealth(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestBody ProfileAndBillingDtos.StealthUpdateRequest req) {
        return billingAndProfileService.updateStealthSettings(principal.userId(), req);
    }

    @PostMapping("/billing/checkout")
    public AuthDtos.OwnUserDto checkout(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @Valid @RequestBody ProfileAndBillingDtos.CheckoutRequest req) {
        requireDemoEnabled("生产环境已禁用直接开通接口，请通过 Stripe 收银台会话 /api/billing/create-checkout-session 完成支付");
        return billingAndProfileService.checkoutSubscription(principal.userId(), req);
    }

    @PostMapping("/billing/demo-downgrade")
    public AuthDtos.OwnUserDto demoDowngrade(@AuthenticationPrincipal AuthUserPrincipal principal) {
        requireDemoEnabled("生产环境已禁用演示降级接口");
        return billingAndProfileService.downgradeToFreeForDemo(principal.userId());
    }

    private void requireDemoEnabled(String message) {
        if (!demoEndpointsEnabled) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "DEMO_ENDPOINT_DISABLED", message);
        }
    }
}
