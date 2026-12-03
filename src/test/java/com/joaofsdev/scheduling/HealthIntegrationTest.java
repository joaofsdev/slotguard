package com.joaofsdev.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.joaofsdev.scheduling.support.Eventually;
import com.joaofsdev.scheduling.support.IntegrationTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The platform restarts the app when liveness fails and stops sending it traffic when readiness
 * fails. RabbitMQ is in neither: bookings keep working without it (the outbox holds the events). A
 * broker outage is still visible in /actuator/health.
 */
class HealthIntegrationTest extends IntegrationTest {

    @AfterEach
    void restoreBroker() {
        broker.restore();
    }

    @Test
    void shouldBeUpAndShowEachComponentWithoutDetails() throws Exception {
        HttpResponse<String> health = get("/actuator/health");

        assertThat(health.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(health.body(), "$.components.db.status")).isEqualTo("UP");
        assertThat((String) JsonPath.read(health.body(), "$.components.rabbit.status")).isEqualTo("UP");
        assertThat(health.body()).doesNotContain("details", "version", "localhost");
    }

    @Test
    void shouldStayLiveAndReadyWhileTheBrokerIsDown() throws Exception {
        broker.cut();

        Eventually.within(Duration.ofSeconds(15), () -> {
            HttpResponse<String> health = get("/actuator/health");
            assertThat(health.statusCode()).isEqualTo(503);
            assertThat((String) JsonPath.read(health.body(), "$.components.rabbit.status")).isEqualTo("DOWN");
        });
        assertThat(get("/actuator/health/liveness").statusCode()).isEqualTo(200);
        HttpResponse<String> readiness = get("/actuator/health/readiness");
        assertThat(readiness.statusCode()).isEqualTo(200);
        assertThat(readiness.body()).doesNotContain("rabbit");
    }

    @Test
    void shouldIncludeTheDatabaseInReadinessOnly() throws Exception {
        assertThat(get("/actuator/health/readiness").body()).contains("\"db\"", "\"readinessState\"");
        assertThat(get("/actuator/health/liveness").body()).doesNotContain("\"db\"");
    }

    private HttpResponse<String> get(String path) throws Exception {
        try (HttpClient http = HttpClient.newHttpClient()) {
            return http.send(HttpRequest.newBuilder(URI.create(baseUrl() + path)).build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }
}
