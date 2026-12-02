package com.joaofsdev.scheduling.support;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A local stand-in for Resend's {@code POST /emails}, on the JDK's built-in HTTP server: records
 * every request and answers with a configurable status. No real e-mail is ever sent by the tests.
 */
public final class FakeResendApi {

    /** What the sender sent: the headers that matter and the JSON body. */
    public record ReceivedEmail(String authorization, String idempotencyKey, String body) {
    }

    private final HttpServer server;
    private final List<ReceivedEmail> received = new CopyOnWriteArrayList<>();
    private volatile int status = 200;

    private FakeResendApi(HttpServer server) {
        this.server = server;
    }

    public static FakeResendApi start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            FakeResendApi api = new FakeResendApi(server);
            server.createContext("/emails", exchange -> {
                api.received.add(new ReceivedEmail(
                        exchange.getRequestHeaders().getFirst("Authorization"),
                        exchange.getRequestHeaders().getFirst("Idempotency-Key"),
                        new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                byte[] response = "{\"id\":\"fake-email-id\"}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(api.status, response.length);
                exchange.getResponseBody().write(response);
                exchange.close();
            });
            server.start();
            return api;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    public String baseUrl() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    public List<ReceivedEmail> received() {
        return List.copyOf(received);
    }

    public void answerWith(int status) {
        this.status = status;
    }

    public void reset() {
        received.clear();
        status = 200;
    }

    public void stop() {
        server.stop(0);
    }
}
