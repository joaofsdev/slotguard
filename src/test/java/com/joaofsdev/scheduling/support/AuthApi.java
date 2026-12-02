package com.joaofsdev.scheduling.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Drives the real /auth endpoints, so tests can obtain genuine signed tokens. */
public class AuthApi {

    /** Test-only password, used for every account created in tests. */
    public static final String PASSWORD = "test-password-123";

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;

    public AuthApi(MockMvc mockMvc, ObjectMapper objectMapper) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
    }

    public ResultActions register(Map<String, Object> body) throws Exception {
        return postJson("/api/v1/auth/register", body);
    }

    public JsonNode registerProvider(String email, String slug) throws Exception {
        return read(register(Map.of("email", email, "password", PASSWORD, "role", "PROVIDER",
                "name", "Provider " + slug, "timeZone", "America/Sao_Paulo", "slug", slug))
                .andExpect(status().isCreated()));
    }

    public JsonNode registerCustomer(String email) throws Exception {
        return read(register(Map.of("email", email, "password", PASSWORD, "role", "CUSTOMER", "name", "Customer"))
                .andExpect(status().isCreated()));
    }

    public ResultActions login(String email, String password) throws Exception {
        return postJson("/api/v1/auth/login", Map.of("email", email, "password", password));
    }

    /** Logs in with the test password and returns the token response. */
    public JsonNode loginOk(String email) throws Exception {
        return read(login(email, PASSWORD).andExpect(status().isOk()));
    }

    public ResultActions refresh(String refreshToken) throws Exception {
        return postJson("/api/v1/auth/refresh", Map.of("refreshToken", refreshToken));
    }

    public JsonNode read(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private ResultActions postJson(String path, Map<String, ?> body) throws Exception {
        return mockMvc.perform(post(path)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }
}
