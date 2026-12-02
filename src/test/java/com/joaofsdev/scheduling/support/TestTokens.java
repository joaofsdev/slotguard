package com.joaofsdev.scheduling.support;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.util.List;
import java.util.UUID;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Authenticates a MockMvc request as a given user without signing a real token. Authorization
 * rules (roles per URL) still run. Real signed tokens are covered by JwtSecurityIntegrationTest.
 */
public final class TestTokens {

    private TestTokens() {
    }

    public static RequestPostProcessor asProvider(UUID providerId) {
        return as(providerId, "PROVIDER");
    }

    public static RequestPostProcessor asCustomer(UUID customerId) {
        return as(customerId, "CUSTOMER");
    }

    private static RequestPostProcessor as(UUID userId, String role) {
        return jwt()
                .jwt(token -> token.subject(userId.toString()).claim("roles", List.of(role)))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }
}
