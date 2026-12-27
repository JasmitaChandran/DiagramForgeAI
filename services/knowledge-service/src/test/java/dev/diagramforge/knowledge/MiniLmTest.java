package dev.diagramforge.knowledge;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.sun.net.httpserver.HttpServer;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.*;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.json.JsonMapper;

import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

class MiniLmTest {
    @Test
    void verifiesLocalProvenanceAndRejectsRemoteModels() {
        var json = new JsonMapper();
        for (String remote : List.of("remote_host", "remote_model"))
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            MiniLm.verify(
                                    json.valueToTree(
                                            Map.of(
                                                    "models",
                                                    List.of(
                                                            Map.of(
                                                                    "name",
                                                                    MiniLm.MODEL,
                                                                    "digest",
                                                                    MiniLm.DIGEST,
                                                                    remote,
                                                                    "unexpected"))))));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new MiniLm(
                                mock(EmbeddingModel.class),
                                RestClient.builder(),
                                URI.create("https://outside.invalid:443"),
                                true,
                                new SimpleMeterRegistry(), 0));
    }

    @Test
    void batchesSixteenAndRestoresProviderOrderButRejectsDuplicateOrdinals() throws Exception {
        var tags = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        tags.createContext(
                "/api/tags",
                exchange -> {
                    try (exchange) {
                        var body =
                                ("{\"models\":[{\"name\":\""
                                                + MiniLm.MODEL
                                                + "\",\"digest\":\""
                                                + MiniLm.DIGEST
                                                + "\"}]}")
                                        .getBytes(StandardCharsets.UTF_8);
                        exchange.getResponseHeaders().add("Content-Type", "application/json");
                        exchange.sendResponseHeaders(200, body.length);
                        exchange.getResponseBody().write(body);
                    }
                });
        tags.start();
        var metrics = new SimpleMeterRegistry();
        var fake = mock(EmbeddingModel.class);
        var model =
                new MiniLm(
                        fake,
                        RestClient.builder(),
                        URI.create("http://127.0.0.1:" + tags.getAddress().getPort()),
                        true,
                        metrics, 2);
        try {
            when(fake.call(any(EmbeddingRequest.class)))
                    .thenAnswer(
                            call -> {
                                EmbeddingRequest request = call.getArgument(0);
                                var options = (org.springframework.ai.ollama.api.OllamaEmbeddingOptions) request.getOptions();
                                assertEquals(2, options.getNumThread());
                                var vectors = new ArrayList<Embedding>();
                                for (String text : request.getInstructions()) {
                                    float[] value = new float[384];
                                    value[0] = Integer.parseInt(text);
                                    vectors.addFirst(new Embedding(value, vectors.size()));
                                }
                                return new EmbeddingResponse(vectors);
                            });
            var inputs =
                    java.util.stream.IntStream.rangeClosed(1, 17)
                            .mapToObj(String::valueOf)
                            .toList();
            var result = model.embed(inputs);
            for (int index = 0; index < 17; index++)
                assertTrue(result.get(index).startsWith("[" + (index + 1) + ".0,"));
            assertEquals(2, metrics.get("diagramforge.embedding").timer().count());
            float[] v = new float[384];
            v[0] = 1;
            doReturn(new EmbeddingResponse(List.of(new Embedding(v, 0), new Embedding(v, 0))))
                    .when(fake)
                    .call(any(EmbeddingRequest.class));
            assertThrows(IllegalStateException.class, () -> model.embed(List.of("a", "b")));
        } finally {
            tags.stop(0);
            model.stop();
            metrics.close();
        }
    }
}
