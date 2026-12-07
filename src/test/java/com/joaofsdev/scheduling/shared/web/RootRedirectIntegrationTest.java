package com.joaofsdev.scheduling.shared.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.joaofsdev.scheduling.support.IntegrationTest;
import org.junit.jupiter.api.Test;

class RootRedirectIntegrationTest extends IntegrationTest {

    @Test
    void shouldRedirectTheRootToSwaggerUiWithoutAToken() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "/swagger-ui.html"));
    }
}
