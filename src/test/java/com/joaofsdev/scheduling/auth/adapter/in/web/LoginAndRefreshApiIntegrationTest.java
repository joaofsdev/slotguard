package com.joaofsdev.scheduling.auth.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.joaofsdev.scheduling.support.AuthApi;
import com.joaofsdev.scheduling.support.IntegrationTest;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class LoginAndRefreshApiIntegrationTest extends IntegrationTest {

    private static final String EMAIL = "ana@example.com";

    private AuthApi api;

    @BeforeEach
    void setUp() throws Exception {
        api = new AuthApi(mockMvc, objectMapper);
        api.registerProvider(EMAIL, "ana-personal");
    }

    @Test
    void shouldLoginAndReturnBearerTokens() throws Exception {
        api.login("  ANA@example.com ", AuthApi.PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty());
    }

    @Test
    void shouldStoreOnlyTheHashOfTheRefreshToken() throws Exception {
        String refreshToken = api.loginOk(EMAIL).get("refreshToken").asText();

        String storedHash = jdbc.queryForObject("SELECT token_hash FROM refresh_token", String.class);
        assertThat(storedHash).hasSize(64).isNotEqualTo(refreshToken);
    }

    @Test
    void shouldReturn401WithSameProblemForWrongPasswordAndUnknownEmail() throws Exception {
        api.login(EMAIL, "wrong-password")
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:invalid-credentials"))
                .andExpect(jsonPath("$.detail").value("Invalid e-mail or password"));

        api.login("nobody@example.com", AuthApi.PASSWORD)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:invalid-credentials"))
                .andExpect(jsonPath("$.detail").value("Invalid e-mail or password"));
    }

    @Test
    void shouldReturn400WhenLoginBodyIsIncomplete() throws Exception {
        api.login("", "")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:validation-error"));
    }

    @Test
    void shouldRotateRefreshTokenOnEveryUse() throws Exception {
        JsonNode login = api.loginOk(EMAIL);

        JsonNode refreshed = api.read(api.refresh(login.get("refreshToken").asText())
                .andExpect(status().isOk()));

        assertThat(refreshed.get("refreshToken").asText()).isNotEqualTo(login.get("refreshToken").asText());
        assertThat(refreshed.get("accessToken").asText()).isNotBlank();
    }

    /**
     * Replaying a used token revokes the whole family: the attacker's copy and the legitimate
     * client's newest token both stop working.
     */
    @Test
    void shouldRevokeWholeFamilyWhenUsedTokenIsReplayed() throws Exception {
        String first = api.loginOk(EMAIL).get("refreshToken").asText();
        String second = api.read(api.refresh(first).andExpect(status().isOk())).get("refreshToken").asText();

        api.refresh(first)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:refresh-token-reused"));

        api.refresh(second).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_token WHERE revoked_at IS NULL", Integer.class))
                .isZero();
    }

    @Test
    void shouldNotAffectOtherSessionsWhenOneFamilyIsRevoked() throws Exception {
        String phone = api.loginOk(EMAIL).get("refreshToken").asText();
        String laptop = api.loginOk(EMAIL).get("refreshToken").asText();
        api.refresh(phone).andExpect(status().isOk());
        api.refresh(phone).andExpect(status().isUnauthorized()); // replay: revokes the phone family only

        api.refresh(laptop).andExpect(status().isOk());
    }

    @Test
    void shouldReturn401WhenRefreshTokenIsExpired() throws Exception {
        String refreshToken = api.loginOk(EMAIL).get("refreshToken").asText();
        clock.advance(Duration.ofDays(14));

        api.refresh(refreshToken)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:invalid-refresh-token"));
    }

    @Test
    void shouldReturn401WhenRefreshTokenIsUnknown() throws Exception {
        api.refresh("made-up-token")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:invalid-refresh-token"));
    }
}
