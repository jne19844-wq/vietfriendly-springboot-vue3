package com.vietfriendly.config;

import com.vietfriendly.security.ApiRateLimitInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;
import java.nio.file.Paths;

@Configuration
public class WebMvcStaticUploadConfig implements WebMvcConfigurer {

    private final String uploadDir;
    private final ApiRateLimitInterceptor rateLimitInterceptor;

    public WebMvcStaticUploadConfig(
            @Value("${app.storage.upload-dir:./uploads}") String uploadDir,
            ApiRateLimitInterceptor rateLimitInterceptor) {
        this.uploadDir = uploadDir;
        this.rateLimitInterceptor = rateLimitInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(rateLimitInterceptor)
                .addPathPatterns(
                        "/api/auth/login",
                        "/api/auth/register",
                        "/api/chat/translate",
                        "/api/media/verify-face-selfie",
                        "/api/otp/**"
                );
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        Path absolutePath = Paths.get(uploadDir).toAbsolutePath().normalize();
        String locationUri = absolutePath.toUri().toString();
        if (!locationUri.endsWith("/")) {
            locationUri = locationUri + "/";
        }
        registry.addResourceHandler("/uploads/**")
                .addResourceLocations(locationUri)
                .setCachePeriod(3600);
    }
}
