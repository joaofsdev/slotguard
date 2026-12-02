package com.joaofsdev.scheduling.auth.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.joaofsdev.scheduling.support.AuthApi;
import com.joaofsdev.scheduling.support.IntegrationTest;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class RegistrationApiIntegrationTest extends IntegrationTest {

    private AuthApi api;

    @BeforeEach
    void setUp() {
        api = new AuthApi(mockMvc, objectMapper);
    }

    @Test
    void shouldRegisterProviderWithProfileAndHashedPassword() throws Exception {
        api.register(provider("Ana@Example.com", "ana-personal"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("ana@example.com"))
                .andExpect(jsonPath("$.role").value("PROVIDER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        String hash = jdbc.queryForObject(
                "SELECT password_hash FROM user_account WHERE email = 'ana@example.com'", String.class);
        assertThat(hash).startsWith("$2a$").doesNotContain(AuthApi.PASSWORD);
        assertThat(jdbc.queryForObject(
                "SELECT time_zone FROM provider WHERE slug = 'ana-personal'", String.class))
                .isEqualTo("America/Sao_Paulo");
    }

    @Test
    void shouldRegisterCustomerWithProfile() throws Exception {
        String id = api.registerCustomer("bob@example.com").get("id").asText();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM customer WHERE id = ?::uuid", Integer.class, id))
                .isEqualTo(1);
    }

    @Test
    void shouldReturn409WhenEmailIsAlreadyRegisteredIgnoringCase() throws Exception {
        api.registerCustomer("bob@example.com");

        api.register(customer("BOB@example.com"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:email-already-registered"));
    }

    /** The account and the profile are one transaction: a taken slug must not leave an orphan account. */
    @Test
    void shouldReturn409AndCreateNothingWhenSlugIsTaken() throws Exception {
        api.registerProvider("ana@example.com", "ana-personal");

        api.register(provider("other@example.com", "ana-personal"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:slug-already-taken"));

        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM user_account WHERE email = 'other@example.com'", Integer.class)).isZero();
    }

    @Test
    void shouldReturn400WhenProviderOmitsSlug() throws Exception {
        Map<String, Object> body = provider("ana@example.com", "ana-personal");
        body.remove("slug");

        api.register(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:validation-error"))
                .andExpect(jsonPath("$.errors[0].field").value("providerProfileComplete"));
    }

    @Test
    void shouldReturn422WhenTimeZoneIsUnknown() throws Exception {
        Map<String, Object> body = provider("ana@example.com", "ana-personal");
        body.put("timeZone", "Mars/Olympus_Mons");

        api.register(body)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:invalid-time-zone"));
    }

    @Test
    void shouldReturn422WhenSlugIsReserved() throws Exception {
        api.register(provider("ana@example.com", "me"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:invalid-slug"));
    }

    @Test
    void shouldReturn400WhenPasswordIsTooShortOrEmailInvalid() throws Exception {
        Map<String, Object> body = customer("not-an-email");
        body.put("password", "short");

        api.register(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(2));
    }

    @Test
    void shouldReturn422WhenPasswordExceeds72Bytes() throws Exception {
        Map<String, Object> body = customer("bob@example.com");
        body.put("password", "é".repeat(40)); // 40 characters, 80 bytes

        api.register(body)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:password-too-long"));
    }

    private static Map<String, Object> provider(String email, String slug) {
        Map<String, Object> body = new HashMap<>(Map.of("email", email, "password", AuthApi.PASSWORD,
                "role", "PROVIDER", "name", "Ana", "timeZone", "America/Sao_Paulo"));
        body.put("slug", slug);
        return body;
    }

    private static Map<String, Object> customer(String email) {
        return new HashMap<>(Map.of("email", email, "password", AuthApi.PASSWORD, "role", "CUSTOMER", "name", "Bob"));
    }
}
