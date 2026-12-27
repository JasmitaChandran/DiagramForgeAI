package dev.diagramforge.ai;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import tools.jackson.databind.JsonNode;

/** Only locally installed weights may receive a prompt. Model tags are operator settings. */
@Component
class LocalModels {
    private final RestClient ollama;
    private final String primary;
    private final String fallback;

    LocalModels(RestClient.Builder builder, @Value("${spring.ai.ollama.base-url}") URI url,
                @Value("${spring.ai.ollama.chat.options.model}") String primary,
                @Value("${GENERATION_FALLBACK:gemma3:1b}") String fallback) {
        if (!"http".equals(url.getScheme()) || url.getHost() == null ||
                !Set.of("127.0.0.1", "localhost", "ollama", "host.docker.internal").contains(url.getHost())
                || url.getUserInfo() != null || !url.getPath().isEmpty() || url.getQuery() != null ||
                url.getFragment() != null) throw new IllegalArgumentException("Local Ollama URL required");
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        ollama = builder.baseUrl(url.toString()).requestFactory(factory).build();
        this.primary = tag(primary);
        this.fallback = tag(fallback);
    }

    static String tag(String value) {
        if (!value.matches("[a-z0-9][a-z0-9._-]*:[a-z0-9][a-z0-9._-]*") || value.contains("cloud"))
            throw new IllegalArgumentException("Expected a local model:tag");
        return value;
    }

    String select() {
        if (installed(primary)) return primary;
        if (!primary.equals(fallback) && installed(fallback)) return fallback;
        throw new IllegalStateException("No local weights");
    }

    private boolean installed(String name) {
        try {
            var info = ollama.post().uri("/api/show").body(Map.of("model", name)).retrieve().body(JsonNode.class);
            return info != null && !info.has("remote_model") && !info.has("remote_host")
                    && info.path("details").path("format").asString("").equals("gguf");
        } catch (HttpClientErrorException.NotFound missing) {
            return false;
        }
    }
}
