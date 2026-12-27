package dev.diagramforge.ai;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;

import dev.diagramforge.platform.ProjectAccess;

import org.junit.jupiter.api.*;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.net.InetSocketAddress;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

class OwnershipClientTest {
    private final UUID owner = UUID.randomUUID(), project = UUID.randomUUID();
    private final Jwt jwt =
            Jwt.withTokenValue(UUID.randomUUID().toString())
                    .header("alg", "RS256")
                    .subject(owner.toString())
                    .build();
    private final AtomicInteger count = new AtomicInteger();
    private HttpServer server;
    private ProjectAccess access;
    private volatile int status;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        server.createContext(
                "/",
                exchange -> {
                    try (exchange) {
                        count.incrementAndGet();
                        if (!exchange.getRequestURI()
                                        .getPath()
                                        .equals("/api/v1/projects/" + project)
                                || !("Bearer " + jwt.getTokenValue())
                                        .equals(
                                                exchange.getRequestHeaders()
                                                        .getFirst("Authorization"))) {
                            exchange.sendResponseHeaders(403, -1);
                            return;
                        }
                        if (status == 302)
                            exchange.getResponseHeaders().add("Location", base + "/other");
                        exchange.getResponseHeaders().add("Content-Type", "application/json");
                        byte[] body =
                                ("{\"id\":\"" + project + "\"}")
                                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                        exchange.sendResponseHeaders(status, body.length);
                        exchange.getResponseBody().write(body);
                    }
                });
        server.start();
        access = new ProjectAccess(RestClient.builder(), base);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void denied(int code) {
        var failure =
                assertThrows(
                        ResponseStatusException.class, () -> access.requireOwner(project, jwt));
        assertEquals(code, failure.getStatusCode().value());
    }

    @Test
    void retriesOnlyTransientFailuresAndOpensCircuit() {
        status = 503;
        for (int i = 0; i < 5; i++) denied(503);
        assertEquals(10, count.get());
        status = 200;
        denied(503);
        assertEquals(10, count.get());
    }

    @Test
    void denialDoesNotTriggerRetriesOrAnOpenCircuitAndRedirectsAreNeverFollowed() {
        status = 404;
        for (int i = 0; i < 6; i++) denied(404);
        status = 401;
        denied(401);
        status = 302;
        denied(503);
        status = 200;
        assertEquals(owner, access.requireOwner(project, jwt));
        assertEquals(9, count.get());
    }
}
