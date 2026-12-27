package dev.diagramforge.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.sun.net.httpserver.HttpServer;

import dev.diagramforge.platform.ProjectAccess;

import org.junit.jupiter.api.*;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.util.*;

class EvidenceClientTest {
    private final UUID project = UUID.randomUUID(),
            architecture = UUID.randomUUID(),
            owner = UUID.randomUUID(),
            broker = UUID.randomUUID(),
            edge = UUID.randomUUID(),
            decision = UUID.randomUUID(),
            chunk = UUID.randomUUID();
    private final Jwt jwt =
            Jwt.withTokenValue(UUID.randomUUID().toString())
                    .header("alg", "RS256")
                    .subject(owner.toString())
                    .build();
    private final String text =
            "The platform must use asynchronous delivery with three retry attempts.";
    private final String root = "/api/v1/projects/" + project;
    private final JsonMapper json = new JsonMapper();
    private final JobStore jobs = mock(JobStore.class);
    private HttpServer server;
    private ProjectContext knowledge;
    private EvidenceChanges changes;
    private volatile Object result;
    private volatile List<Object> decisions = List.of();

    private Proposal.Source source(String label, String id) {
        return new Proposal.Source(label, UUID.randomUUID(), "1", id, "Policy", text);
    }

    @BeforeEach
    void setup() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                root,
                exchange -> {
                    try (exchange) {
                        if (!("Bearer " + jwt.getTokenValue())
                                .equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                            exchange.sendResponseHeaders(401, -1);
                            return;
                        }
                        String route = exchange.getRequestURI().getPath();
                        Object response = result;
                        if (route.endsWith("/decisions"))
                            response =
                                    List.of(
                                            Map.of(
                                                    "architectureId",
                                                    architecture,
                                                    "decisionId",
                                                    decision,
                                                    "versionId",
                                                    UUID.randomUUID(),
                                                    "revision",
                                                    1,
                                                    "title",
                                                    "Retry",
                                                    "excerpt",
                                                    "Policy"));
                        if (route.endsWith("/architectures/" + architecture))
                            response =
                                    Map.of(
                                            "branch",
                                            Map.of("revision", 3),
                                            "version",
                                            Map.of(
                                                    "graph",
                                                    Map.of(
                                                            "nodes",
                                                            List.of(
                                                                    Map.of(
                                                                            "componentType",
                                                                            "MESSAGE_BROKER",
                                                                            "id",
                                                                            broker)),
                                                            "edges",
                                                            List.of(
                                                                    Map.of(
                                                                            "id",
                                                                            edge,
                                                                            "sourceNodeId",
                                                                            broker,
                                                                            "targetNodeId",
                                                                            UUID.randomUUID(),
                                                                            "communicationType",
                                                                            "ASYNCHRONOUS")),
                                                            "decisions",
                                                            decisions)));
                        var bytes = json.writeValueAsBytes(response);
                        exchange.getResponseHeaders().add("Content-Type", "application/json");
                        exchange.sendResponseHeaders(200, bytes.length);
                        exchange.getResponseBody().write(bytes);
                    }
                });
        server.start();
        var base = "http://127.0.0.1:" + server.getAddress().getPort();
        knowledge = new ProjectContext(RestClient.builder(), base);
        var access = mock(ProjectAccess.class);
        when(access.requireOwner(project, jwt)).thenReturn(owner);
        changes = new EvidenceChanges(access, knowledge, jobs, RestClient.builder(), base);
        result =
                new ProjectContext.Response(
                        "HYBRID", 12, text.length(), List.of(source("D1", chunk.toString())));
    }

    @AfterEach
    void close() {
        server.stop(0);
    }

    @Test
    void rejectsInconsistentProvenanceAndBudget() {
        assertEquals("RETRIEVED", knowledge.lookup(project, jwt, "Delivery").status());
        var good = source("D1", chunk.toString());
        for (var invalid :
                List.of(
                        new ProjectContext.Response(
                                "LEXICAL", 2, text.length(), List.of(source("D1", "1-1-1-1-1"))),
                        new ProjectContext.Response(
                                "HYBRID",
                                2,
                                2 * text.length(),
                                List.of(good, source("D2", chunk.toString()))),
                        new ProjectContext.Response(
                                "HYBRID",
                                2,
                                2 * text.length(),
                                List.of(good, source("D1", UUID.randomUUID().toString()))),
                        new ProjectContext.Response("HYBRID", 2, 1, List.of(good)),
                        new ProjectContext.Response(
                                "UNEXPECTED", 2, text.length(), List.of(good)))) {
            result = invalid;
            assertEquals("UNAVAILABLE", knowledge.lookup(project, jwt, "Delivery").status());
        }
    }

    @Test
    void groundedChangeRequiresReviewOfCurrentConflictingDecision() {
        var request = new EvidenceChanges.Request(architecture, 3L, "Check delivery", true);
        decisions =
                List.of(
                        Map.of(
                                "id",
                                decision,
                                "status",
                                "ACCEPTED",
                                "title",
                                "Avoid retries",
                                "nodeIds",
                                List.of(broker)));
        var review = changes.propose(project, jwt, request);
        assertEquals(List.of(decision), review.decisionConflicts());
        assertEquals(List.of(edge), review.edges());
        assertEquals(4, review.retry().get("maxAttempts"));
        assertEquals(chunk.toString(), review.additions().get(broker).getFirst().chunkId());
        assertNull(review.jobId());
        verifyNoInteractions(jobs);
        decisions =
                List.of(Map.of("id", decision, "status", "SUPERSEDED", "title", "Avoid retries"));
        var current =
                changes.propose(
                        project,
                        jwt,
                        new EvidenceChanges.Request(architecture, 3L, "Check delivery", false));
        assertTrue(current.decisionConflicts().isEmpty());
        assertEquals("PROPOSED", current.decision().status());
    }
}
