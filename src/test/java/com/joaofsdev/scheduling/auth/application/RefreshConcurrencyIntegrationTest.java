package com.joaofsdev.scheduling.auth.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.joaofsdev.scheduling.auth.application.port.in.AuthUseCase;
import com.joaofsdev.scheduling.auth.domain.RefreshTokenReusedException;
import com.joaofsdev.scheduling.support.AuthApi;
import com.joaofsdev.scheduling.support.IntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Two requests racing with the same refresh token: the row lock makes them run one after the
 * other, so exactly one rotates the token and the other is treated as a replay. Without the lock
 * both could read "not revoked" and both would get a valid new token.
 */
class RefreshConcurrencyIntegrationTest extends IntegrationTest {

    private static final int THREADS = 2;

    @Autowired
    private AuthUseCase auth;

    @Test
    void shouldLetOnlyOneConcurrentRefreshSucceed() throws Exception {
        AuthApi api = new AuthApi(mockMvc, objectMapper);
        api.registerCustomer("bob@example.com");
        String refreshToken = api.loginOk("bob@example.com").get("refreshToken").asText();

        CountDownLatch startTogether = new CountDownLatch(1);
        List<Future<?>> results = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(THREADS)) {
            for (int i = 0; i < THREADS; i++) {
                results.add(executor.submit(() -> {
                    startTogether.await();
                    return auth.refresh(refreshToken);
                }));
            }
            startTogether.countDown();
        }

        int succeeded = 0;
        int rejectedAsReplay = 0;
        for (Future<?> result : results) {
            try {
                result.get();
                succeeded++;
            } catch (ExecutionException ex) {
                assertThat(ex.getCause()).isInstanceOf(RefreshTokenReusedException.class);
                rejectedAsReplay++;
            }
        }
        assertThat(succeeded).isEqualTo(1);
        assertThat(rejectedAsReplay).isEqualTo(1);
    }
}
