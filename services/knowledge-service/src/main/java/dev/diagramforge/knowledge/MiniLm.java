package dev.diagramforge.knowledge;

import jakarta.annotation.PreDestroy;

import org.springframework.ai.embedding.*;
import org.springframework.ai.ollama.api.OllamaEmbeddingOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

@Component
class MiniLm {
    static final String MODEL = "all-minilm:22m";
    static final String DIGEST = "1b226e2802dbb772b5fc32a58f103ca1804ef7501331012de126ab22f67475ef";
    static final String VERSION = MODEL + "@" + DIGEST;
    private final EmbeddingModel model;
    private final RestClient ollama;
    final boolean enabled;
    private final Integer threads;
    private final io.micrometer.core.instrument.Timer latency;
    private final ExecutorService calls =
            new ThreadPoolExecutor(
                    1,
                    1,
                    0,
                    TimeUnit.SECONDS,
                    new ArrayBlockingQueue<>(4),
                    new ThreadPoolExecutor.AbortPolicy());

    MiniLm(
            EmbeddingModel model,
            RestClient.Builder builder,
            @Value("${spring.ai.ollama.base-url}") URI uri,
            @Value("${EMBEDDINGS_ENABLED:false}") boolean enabled,
            io.micrometer.core.instrument.MeterRegistry metrics,
            @Value("${OLLAMA_THREADS:0}") int threads) {
        if (threads < 0 || threads > 128) throw new IllegalArgumentException("Invalid Ollama thread count");
        this.threads = threads == 0 ? null : threads;
        this.latency = metrics.timer("diagramforge.embedding");
        if (!uri.toString()
                .matches(
                        "http://(localhost|127[.]0[.]0[.]1|ollama|host[.]docker[.]internal):[0-9]+"))
            throw new IllegalArgumentException("Local Ollama URL required");
        this.model = model;
        this.enabled = enabled;
        var factory =
                new JdkClientHttpRequestFactory(
                        HttpClient.newBuilder()
                                .connectTimeout(Duration.ofSeconds(1))
                                .followRedirects(HttpClient.Redirect.NEVER)
                                .build());
        factory.setReadTimeout(Duration.ofSeconds(2));
        this.ollama = builder.baseUrl(uri.toString()).requestFactory(factory).build();
    }

    static void verify(JsonNode tags) {
        for (var entry : tags.path("models"))
            if (MODEL.equals(entry.path("name").asString(""))
                    && DIGEST.equals(entry.path("digest").asString(""))
                    && !entry.has("remote_host")
                    && !entry.has("remote_model")) return;
        throw new IllegalStateException("Missing or incompatible local MiniLM");
    }

    static String vector(float[] values) {
        if (values.length != 384) throw new IllegalArgumentException("Dimension mismatch");
        double sum = 0;
        for (float value : values) sum += (double) value * value;
        if (!Double.isFinite(sum) || sum == 0)
            throw new IllegalArgumentException("Invalid embedding");
        return Arrays.toString(values);
    }

    List<String> embed(List<String> inputs) {
        if (!enabled) throw new IllegalStateException("Embeddings disabled");
        verify(ollama.get().uri("/api/tags").retrieve().body(JsonNode.class));
        var options =
                OllamaEmbeddingOptions.builder()
                        .model(MODEL)
                        .numThread(threads)
                        .numCtx(Chunker.WINDOW)
                        .truncate(false)
                        .build();
        var vectors = new ArrayList<String>();
        for (int offset = 0; offset < inputs.size(); offset += 16) {
            var batch = inputs.subList(offset, Math.min(inputs.size(), offset + 16));
            var future =
                    calls.submit(
                            () ->
                                    latency.record(
                                            () ->
                                                    model.call(new EmbeddingRequest(batch, options))
                                                            .getResults()));
            try {
                var rows = future.get(6, TimeUnit.SECONDS);
                if (rows.size() != batch.size())
                    throw new IllegalStateException("Missing embeddings");
                // Preserve chunk provenance even if an embedding provider reorders a batch.
                var ordered = new String[batch.size()];
                for (var row : rows) {
                    int index = row.getIndex();
                    if (index < 0 || index >= ordered.length || ordered[index] != null)
                        throw new IllegalStateException("Invalid embedding index");
                    ordered[index] = vector(row.getOutput());
                }
                vectors.addAll(List.of(ordered));
            } catch (Exception error) {
                future.cancel(true);
                if (error instanceof InterruptedException) Thread.currentThread().interrupt();
                throw new IllegalStateException("Embedding failed", error);
            }
        }
        return vectors;
    }

    @PreDestroy
    void stop() {
        calls.shutdownNow();
    }
}
