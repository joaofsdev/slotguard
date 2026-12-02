package com.joaofsdev.scheduling.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.joaofsdev.scheduling.support.AuthApi;
import com.joaofsdev.scheduling.support.IntegrationTest;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * End to end: tokens obtained from the real /auth/login, sent to a protected route. Covers the
 * correct role, the wrong role, and tokens that are expired, malformed or tampered with.
 */
class RoleBasedAccessIntegrationTest extends IntegrationTest {

    private static final String PROVIDER_ROUTE = "/api/v1/providers/me/offerings";

    private String providerToken;
    private String customerToken;

    @BeforeEach
    void setUp() throws Exception {
        AuthApi api = new AuthApi(mockMvc, objectMapper);
        api.registerProvider("ana@example.com", "ana-personal");
        api.registerCustomer("bob@example.com");
        providerToken = api.loginOk("ana@example.com").get("accessToken").asText();
        customerToken = api.loginOk("bob@example.com").get("accessToken").asText();
    }

    @Test
    void shouldAllowProviderOnProviderRoute() throws Exception {
        callWith(providerToken).andExpect(status().isOk());
    }

    @Test
    void shouldReturn403WhenCustomerCallsProviderRoute() throws Exception {
        callWith(customerToken)
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:forbidden"));
    }

    @Test
    void shouldAcceptTokenJustBeforeExpiry() throws Exception {
        clock.advance(Duration.ofMinutes(14));

        callWith(providerToken).andExpect(status().isOk());
    }

    /** 15 min lifetime + the decoder's default 60 s tolerance for clock skew between servers. */
    @Test
    void shouldReturn401WhenAccessTokenIsExpired() throws Exception {
        clock.advance(Duration.ofMinutes(15).plusSeconds(61));

        expectUnauthorized(callWith(providerToken));
    }

    @Test
    void shouldReturn401WhenAccessTokenIsMalformed() throws Exception {
        expectUnauthorized(callWith("this.is.not-a-jwt"));
    }

    /**
     * Changing one character of the signature must invalidate the token. A character in the middle
     * is used: the last base64url character also carries padding bits, so changing it might not
     * change any decoded byte.
     */
    @Test
    void shouldReturn401WhenSignatureIsTamperedWith() throws Exception {
        int position = providerToken.length() - 10;
        char original = providerToken.charAt(position);
        String tampered = providerToken.substring(0, position) + (original == 'A' ? 'B' : 'A')
                + providerToken.substring(position + 1);

        expectUnauthorized(callWith(tampered));
    }

    @Test
    void shouldReturn401WithoutToken() throws Exception {
        expectUnauthorized(mockMvc.perform(get(PROVIDER_ROUTE)));
    }

    private ResultActions callWith(String token) throws Exception {
        return mockMvc.perform(get(PROVIDER_ROUTE).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private static void expectUnauthorized(ResultActions result) throws Exception {
        result.andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:unauthorized"));
    }
}
