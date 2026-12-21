package com.orderingsystem.restaurant.infra.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderingsystem.common.security.InternalApiAuthenticationFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

@Configuration
public class InternalApiFilterConfig {

    @Bean
    public FilterRegistrationBean<InternalApiAuthenticationFilter> internalApiAuthenticationFilter(
            @Value("${internal-api.secret}") String internalApiSecret, ObjectMapper objectMapper) {
        FilterRegistrationBean<InternalApiAuthenticationFilter> registration = new FilterRegistrationBean<>(
                new InternalApiAuthenticationFilter(internalApiSecret, objectMapper));
        registration.addUrlPatterns("/api/internal/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

}
