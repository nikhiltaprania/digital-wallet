package com.digitalwallet.auth.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * CORS for the browser SPA (docs/15). Login (POST /auth/token) and JWKS are called
 * directly from the web app's origin, so the auth-server must allow it. Origins are
 * configurable ({@code WEB_CORS_ALLOWED_ORIGIN_PATTERNS}); the default allows any
 * localhost port for local development.
 */
@Configuration
public class CorsConfig implements WebMvcConfigurer {

    private final List<String> originPatterns;

    public CorsConfig(@Value("${web.cors.allowed-origin-patterns:http://localhost:*,http://127.0.0.1:*}")
                      List<String> originPatterns) {
        this.originPatterns = originPatterns;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOriginPatterns(originPatterns.toArray(String[]::new))
                .allowedMethods("GET", "POST", "OPTIONS")
                .allowedHeaders("Authorization", "Content-Type")
                .allowCredentials(true)
                .maxAge(3600);
    }
}
