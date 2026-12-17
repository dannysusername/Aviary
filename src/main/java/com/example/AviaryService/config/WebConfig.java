package com.example.AviaryService.config;

import java.util.List;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final CurrentAircraftResolver currentAircraftResolver;
    private final GuestGuardInterceptor guestGuard;

    public WebConfig(CurrentAircraftResolver currentAircraftResolver, GuestGuardInterceptor guestGuard) {
        this.currentAircraftResolver = currentAircraftResolver;
        this.guestGuard = guestGuard;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(guestGuard);
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(currentAircraftResolver);
    }
}
