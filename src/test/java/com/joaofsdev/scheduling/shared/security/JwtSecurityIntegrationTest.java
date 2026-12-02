package com.joaofsdev.scheduling.shared.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.joaofsdev.scheduling.support.IntegrationTest;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Exercises the real JwtDecoder with signed tokens: signature, expiry, issuer and role mapping.
 * The other integration tests use the jwt() shortcut, which skips this decoding.
 */
class JwtSecurityIntegrationTest extends IntegrationTest {

    private static final String PROTECTED = "/api/v1/providers/me/availability";

    @Autowired
    private JwtProperties properties;

    private UUID providerId;

    @BeforeEach
    void createProvider() {
        providerId = given.provider("ana-personal");
    }

    @Test
    void shouldAcceptTokenSignedWithConfiguredKey() throws Exception {
        String token = sign(properties.signingKey(), properties.issuer(), "PROVIDER", clock.instant());

        mockMvc.perform(get(PROTECTED).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void shouldReturn401WhenTokenIsExpired() throws Exception {
        String token = sign(properties.signingKey(), properties.issuer(), "PROVIDER", clock.instant());
        clock.advance(Duration.ofMinutes(20)); // past expiry and the default 60s clock skew

        expectUnauthorized(token);
    }

    @Test
    void shouldReturn401WhenSignedWithAnotherKey() throws Exception {
        SecretKey otherKey = new SecretKeySpec(Base64.getDecoder()
                .decode("b3RoZXIta2V5LW90aGVyLWtleS1vdGhlci1rZXktMDA="), "HmacSHA256");

        expectUnauthorized(sign(otherKey, properties.issuer(), "PROVIDER", clock.instant()));
    }

    @Test
    void shouldReturn401WhenIssuerIsWrong() throws Exception {
        expectUnauthorized(sign(properties.signingKey(), "someone-else", "PROVIDER", clock.instant()));
    }

    @Test
    void shouldReturn401WhenTokenIsGarbage() throws Exception {
        expectUnauthorized("not-a-jwt");
    }

    @Test
    void shouldReturn403WhenRoleClaimDoesNotAllowRoute() throws Exception {
        String token = sign(properties.signingKey(), properties.issuer(), "CUSTOMER", clock.instant());

        mockMvc.perform(get(PROTECTED).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void shouldKeepHealthEndpointPublic() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    private void expectUnauthorized(String token) throws Exception {
        mockMvc.perform(get(PROTECTED).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:unauthorized"));
    }

    private String sign(SecretKey key, String issuer, String role, Instant issuedAt) {
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(providerId.toString())
                .issuedAt(issuedAt)
                .expiresAt(issuedAt.plus(Duration.ofMinutes(15)))
                .claim(SecurityConfig.ROLES_CLAIM, List.of(role))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
