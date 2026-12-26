package com.vietfriendly.controller;

import com.vietfriendly.config.SocialLoginProperties;
import com.vietfriendly.dto.AuthDtos;
import com.vietfriendly.dto.SocialDtos;
import com.vietfriendly.service.SocialLoginFlow;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.Map;

@RestController
@RequestMapping("/api/auth/social")
public class SocialLoginController {
    private final SocialLoginFlow flow;
    private final SocialLoginProperties settings;

    public SocialLoginController(SocialLoginFlow flow, SocialLoginProperties settings) {
        this.flow = flow;
        this.settings = settings;
    }

    @GetMapping("/providers")
    public Map<String, Object> providers() {
        return flow.providers();
    }

    @PostMapping("/{provider}/start")
    public Map<String, String> start(@PathVariable String provider) {
        return flow.start(provider);
    }

    @GetMapping("/google/callback")
    public ResponseEntity<Void> google(@RequestParam Map<String, String> params) {
        return callback("google", params);
    }

    @PostMapping(value = "/apple/callback", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<Void> apple(@RequestParam Map<String, String> params) {
        return callback("apple", params);
    }

    private ResponseEntity<Void> callback(String provider, Map<String, String> params) {
        if (!settings.enabled(provider)) return ResponseEntity.notFound().build();
        String target = flow.callback(provider, params.get("state"), params.get("code"), params.get("error"));
        return ResponseEntity.status(HttpStatus.SEE_OTHER).cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer").location(URI.create(target)).build();
    }

    @PostMapping("/exchange")
    public Object exchange(@Valid @RequestBody SocialDtos.Exchange request) {
        return flow.exchange(request);
    }

    @PostMapping("/register")
    public AuthDtos.AuthResponse register(@Valid @RequestBody SocialDtos.Register request) {
        return flow.register(request);
    }

    @PostMapping("/link")
    public AuthDtos.AuthResponse link(@Valid @RequestBody SocialDtos.Link request) {
        return flow.link(request);
    }
}
