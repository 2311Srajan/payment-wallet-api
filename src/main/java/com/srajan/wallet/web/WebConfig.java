package com.srajan.wallet.web;

import com.srajan.wallet.service.IdempotencyService;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Lets the GitHub Pages demo and local front ends call the API. */
@Configuration
public class WebConfig implements WebMvcConfigurer {
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins("https://2311srajan.github.io", "http://localhost:5500", "http://127.0.0.1:5500")
                .allowedMethods("GET", "POST")
                .allowedHeaders("Content-Type", "Idempotency-Key")
                .exposedHeaders(IdempotencyService.REPLAY_HEADER);
    }
}
