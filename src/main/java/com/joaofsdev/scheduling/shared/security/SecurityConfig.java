package com.joaofsdev.scheduling.shared.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Stateless JWT security.
 *
 * <p>Role checks live here, by URL, so all access rules can be read in one place. Ownership checks
 * ("is this booking yours?") need data, so they live in the use cases.
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    /** Claim that carries the user's roles, e.g. ["PROVIDER"]. */
    public static final String ROLES_CLAIM = "roles";

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityProblemHandler problemHandler) throws Exception {
        return http
                // CSRF protects cookie-based sessions. The token travels in the Authorization header,
                // which a browser never attaches automatically, so CSRF does not apply.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // "/" only redirects to the Swagger UI (RootRedirectController).
                        .requestMatchers(HttpMethod.GET, "/").permitAll()
                        .requestMatchers("/actuator/health/**", "/v3/api-docs/**", "/swagger-ui/**",
                                "/swagger-ui.html").permitAll()
                        // Counters and timings only, no personal data. Not exposed in production by
                        // default (management.endpoints.web.exposure.include=health); ADR 0008 lists
                        // how to expose it safely for a scraper (private port or credentials).
                        .requestMatchers("/actuator/prometheus").permitAll()
                        .requestMatchers("/api/v1/auth/**").permitAll()
                        .requestMatchers("/api/v1/providers/me/**").hasRole("PROVIDER")
                        .requestMatchers(HttpMethod.GET, "/api/v1/providers/*/slots").permitAll()
                        // A provider's public catalogue. /providers/me/offerings matched the rule above.
                        .requestMatchers(HttpMethod.GET, "/api/v1/providers/*/offerings").permitAll()
                        .requestMatchers("/api/v1/customers/me/**").hasRole("CUSTOMER")
                        .requestMatchers(HttpMethod.POST, "/api/v1/bookings").hasRole("CUSTOMER")
                        .requestMatchers(HttpMethod.GET, "/api/v1/bookings/*").hasAnyRole("CUSTOMER", "PROVIDER")
                        // Cancel: both roles; whether this user owns the booking is checked in the use case.
                        .requestMatchers(HttpMethod.POST, "/api/v1/bookings/*/cancel").hasAnyRole("CUSTOMER", "PROVIDER")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler))
                .build();
    }

    /**
     * Verifies the HMAC signature, the expiry (against the injected Clock, so tests control time)
     * and the issuer.
     */
    @Bean
    JwtDecoder jwtDecoder(JwtProperties properties, Clock clock) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(properties.signingKey())
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        JwtTimestampValidator timestampValidator = new JwtTimestampValidator();
        timestampValidator.setClock(clock);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                timestampValidator, new JwtIssuerValidator(properties.issuer())));
        return decoder;
    }

    /**
     * Signs access tokens with the same HMAC key the decoder verifies. HS256 (shared secret) fits
     * because this service both issues and verifies its tokens. If other services had to verify
     * them, RS256 would be the choice: they would get only the public key.
     */
    @Bean
    JwtEncoder jwtEncoder(JwtProperties properties) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(properties.signingKey()));
    }

    /** Maps the "roles" claim to Spring authorities: "PROVIDER" becomes ROLE_PROVIDER. */
    private static JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName(ROLES_CLAIM);
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }
}
