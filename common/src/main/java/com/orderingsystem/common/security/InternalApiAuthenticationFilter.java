package com.orderingsystem.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderingsystem.common.exception.ErrorDTO;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

@Slf4j
public class InternalApiAuthenticationFilter extends OncePerRequestFilter {

    private final byte[] secret;
    private final ObjectMapper objectMapper;

    public InternalApiAuthenticationFilter(String secret, ObjectMapper objectMapper) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("internal-api.secret 설정이 비어있습니다.");
        }
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String apiKey = request.getHeader(InternalApiHeaders.INTERNAL_API_KEY);

        if (!isValid(apiKey)) {
            log.warn("내부 API 인증 실패. Method : [{}], URI : [{}], Remote Addr : [{}]", request.getMethod(),
                    request.getRequestURI(), request.getRemoteAddr());
            writeUnauthorized(response);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private boolean isValid(String apiKey) {
        if (apiKey==null){
            return false;
        }
        return MessageDigest.isEqual(secret, apiKey.getBytes(StandardCharsets.UTF_8));
    }

    private void writeUnauthorized(HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getWriter(), ErrorDTO.builder()
                .code(HttpStatus.UNAUTHORIZED.getReasonPhrase())
                .message("내부 API 인증에 실패했습니다.")
                .build());
    }

}
