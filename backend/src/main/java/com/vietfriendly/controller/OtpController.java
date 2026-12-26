package com.vietfriendly.controller;

import com.vietfriendly.dto.AuthDtos;
import com.vietfriendly.security.AuthUserPrincipal;
import com.vietfriendly.service.OtpVerificationService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/otp")
public class OtpController {

    private final OtpVerificationService otpService;

    public OtpController(OtpVerificationService otpService) {
        this.otpService = otpService;
    }

    @PostMapping("/phone/send")
    public Map<String, Object> sendPhoneOtp(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestBody Map<String, String> body) {
        return otpService.sendPhoneOtp(principal.userId(), body.get("phone"));
    }

    @PostMapping("/phone/verify")
    public AuthDtos.OwnUserDto verifyPhoneOtp(
            @AuthenticationPrincipal AuthUserPrincipal principal,
            @RequestBody Map<String, String> body) {
        return otpService.verifyPhoneOtp(principal.userId(), body.get("phone"), body.get("code"));
    }
}
