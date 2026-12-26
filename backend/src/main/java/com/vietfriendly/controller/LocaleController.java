package com.vietfriendly.controller;

import com.vietfriendly.service.GeoIpLanguageService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/locale")
public class LocaleController {

    private final GeoIpLanguageService geoIpLanguageService;

    public LocaleController(GeoIpLanguageService geoIpLanguageService) {
        this.geoIpLanguageService = geoIpLanguageService;
    }

    @GetMapping("/detect")
    public GeoIpLanguageService.LocaleDetectionResult detect(
            HttpServletRequest request,
            @RequestParam(required = false) String ip) {
        return geoIpLanguageService.detect(request, ip);
    }
}
