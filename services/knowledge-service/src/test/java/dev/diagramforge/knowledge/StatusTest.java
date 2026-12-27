package dev.diagramforge.knowledge;

import static org.junit.jupiter.api.Assertions.*;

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

    @BeforeAll
    static void start() {
        context = new SpringApplicationBuilder(KnowledgeApplication.class)
                .run("--server.port=0", "--server.address=127.0.0.1", "--management.tracing.export.enabled=false");
        baseUrl = "http://127.0.0.1:" + ((WebServerApplicationContext) context).getWebServer().getPort();
    }

    @AfterAll
    static void stop() {
        if (context != null) context.close();
        CLIENT.close();
    }

    @Test
    void reportsBuildIdentityAndHealth() throws Exception {
        var status = send("GET", "/api/v1/knowledge/status");
        assertEquals(200, status.statusCode());
        var body = new JsonMapper().readTree(status.body());
        assertEquals("knowledge-service", body.get("service").asString());
        assertFalse(body.get("version").asString().isBlank());
        assertEquals(200, send("GET", "/actuator/health").statusCode());
        assertTrue(send("GET", "/actuator/prometheus").body().contains("jvm_memory_used_bytes"));
    }

    @Test
    void deniesWritesAndUnlistedPaths() throws Exception {
        assertForbidden(send("POST", "/api/v1/knowledge/status"));
        assertForbidden(send("GET", "/actuator/env"));
        assertForbidden(send("GET", "/api/v1/other/status"));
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

    @Test
    void onlyEmbeddingsAreConfigured() {
        assertEquals(1, context.getBeansOfType(org.springframework.ai.embedding.EmbeddingModel.class).size());
        assertTrue(context.getBeansOfType(org.springframework.ai.chat.model.ChatModel.class).isEmpty());
    }
}
