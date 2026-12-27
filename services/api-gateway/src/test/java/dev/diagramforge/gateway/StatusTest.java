package dev.diagramforge.gateway;

import static org.junit.jupiter.api.Assertions.*;

import static org.mockito.Mockito.*;

import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.json.JsonMapper;

class StatusTest {

    private static final HttpClient CLIENT = HttpClient.newHttpClient();
    private static ConfigurableApplicationContext context;
    private static String baseUrl;
    private static HttpServer upstream;
    private static final HttpHandler handler = mock(HttpHandler.class);

    @BeforeAll
    static void start() throws Exception {
        upstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        upstream.createContext("/", handler);
        upstream.start();
        context = new SpringApplicationBuilder(ApiGatewayApplication.class)
                .run("--ARCHITECTURE_SERVICE_URL=http://127.0.0.1:" + upstream.getAddress().getPort(),
                        "--AI_SERVICE_URL=http://127.0.0.1:0", "--server.port=0", "--server.address=127.0.0.1", "--management.tracing.export.enabled=false");
        baseUrl = "http://127.0.0.1:" + ((WebServerApplicationContext) context).getWebServer().getPort();
    }

    @AfterAll
    static void stop() {
        if (context != null) context.close();
        if (upstream != null) upstream.stop(0);
        CLIENT.close();
    }

    @Test
    void reportsBuildIdentityAndHealth() throws Exception {
        var status = send("GET", "/api/v1/gateway/status");
        assertEquals(200, status.statusCode());
        var body = new JsonMapper().readTree(status.body());
        assertEquals("api-gateway", body.get("service").asString());
        assertFalse(body.get("version").asString().isBlank());
        assertEquals(200, send("GET", "/actuator/health").statusCode());
        assertTrue(send("GET", "/actuator/prometheus").body().contains("jvm_memory_used_bytes"));
    }

    @Test
    void deniesWritesAndUnlistedPaths() throws Exception {
        assertForbidden(send("POST", "/api/v1/gateway/status"));
        assertForbidden(send("GET", "/actuator/env"));
        assertForbidden(send("GET", "/api/v1/other/status"));
    }

    @Test
    void forwardsOnlyTheAllowedPathAndStripsCredentials() throws Exception {
        var path = "/api/v1/architecture/status";
        doAnswer(invocation -> {
            try (com.sun.net.httpserver.HttpExchange exchange = invocation.getArgument(0)) {
                boolean safe = path.equals(exchange.getRequestURI().getPath())
                        && !exchange.getRequestHeaders().containsKey("Authorization")
                        && !exchange.getRequestHeaders().containsKey("Cookie");
                exchange.sendResponseHeaders(safe ? 204 : 400, -1);
            }
            return null;
        }).when(handler).handle(any());
        var request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .header("Authorization", java.util.UUID.randomUUID().toString())
                .header("Cookie", java.util.UUID.randomUUID().toString())
                .timeout(Duration.ofSeconds(8)).build();
        assertEquals(204, CLIENT.send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
        verify(handler).handle(any());
    }

    @Test
    void reportsUnavailableUpstreamWithoutLeakingConnectionDetails() throws Exception {
        var result = send("GET", "/api/v1/ai/status");
        assertEquals(503, result.statusCode());
        assertEquals(503, new JsonMapper().readTree(result.body()).get("status").asInt());
        assertFalse(result.body().contains("127.0.0.1"));
        assertForbidden(send("GET", "/internal/unavailable"));
    }

    private static void assertForbidden(HttpResponse<String> response) {
        assertEquals(403, response.statusCode());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("application/problem+json"));
        assertEquals(403, new JsonMapper().readTree(response.body()).get("status").asInt());
    }

    private static HttpResponse<String> send(String method, String path) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(8)).method(method, HttpRequest.BodyPublishers.noBody()).build();
        return CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
