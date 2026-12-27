package dev.diagramforge.ai;

import static dev.diagramforge.ai.ChangePlanning.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.json.JsonMapper;

import java.util.*;

class ChangePlanningTest {
    final UUID service = UUID.randomUUID(),
            peer = UUID.randomUUID(),
            broker = UUID.randomUUID(),
            store = UUID.randomUUID();

    Map<String, Object> node(UUID id, String type, String name) {
        return Map.of("id", id, "componentType", type, "displayName", name, "technology", name);
    }

    Map<String, Object> edge(UUID a, UUID b, String mode) {
        return Map.of("sourceNodeId", a, "targetNodeId", b, "communicationType", mode);
    }

    Base candidates(String prompt) {
        var graph =
                new JsonMapper()
                        .valueToTree(
                                Map.of(
                                        "nodes",
                                        List.of(
                                                node(service, "MICROSERVICE", "User Service"),
                                                        node(
                                                                peer,
                                                                "MICROSERVICE",
                                                                "Template Service"),
                                                node(broker, "MESSAGE_BROKER", "RabbitMQ"),
                                                        node(store, "DATABASE", "Storage")),
                                        "edges",
                                        List.of(
                                                edge(service, peer, "SYNCHRONOUS"),
                                                edge(peer, broker, "ASYNCHRONOUS"),
                                                edge(service, store, "DATABASE_ACCESS"),
                                                edge(peer, store, "DATABASE_ACCESS"))));
        return choices(UUID.randomUUID(), UUID.randomUUID(), 9, graph, prompt);
    }

    @Test
    void limitsIrreversibleOptionsAndScopesAsyncRetryToNamedTarget() {
        var scoped = candidates("Retry at Template Service");
        var options = scoped.options();
        var retry =
                options.stream()
                        .filter(o -> o.action() == Action.RETRY_DLQ)
                        .findFirst()
                        .orElseThrow();
        assertEquals("SCOPED", retry.technology());
        assertEquals(peer, retry.targetId());
        assertTrue(
                options.stream()
                        .anyMatch(
                                o ->
                                        o.action() == Action.CIRCUIT_BREAKER
                                                && service.equals(o.targetId())
                                                && peer.equals(o.peerId())));
        assertTrue(
                candidates("Do not remove the shared database").options().stream()
                        .noneMatch(o -> o.action() == Action.REMOVE_DATABASE));
        assertTrue(
                candidates("Remove the shared database").options().stream()
                        .anyMatch(
                                o ->
                                        o.action() == Action.REMOVE_DATABASE
                                                && store.equals(o.targetId())));
        assertThrows(
                ResponseStatusException.class,
                () -> choices(service, peer, 1, new JsonMapper().createObjectNode(), "Add cache"));
    }

    @Test
    void warnsOnConflictingBrokerEvidenceAndRejectsInventedSources() {
        var prompt = "Replace RabbitMQ with Kafka";
        var base = candidates(prompt);
        var doc =
                new Proposal.Source(
                        "D1",
                        UUID.randomUUID(),
                        "1",
                        UUID.randomUUID().toString(),
                        "Notes",
                        "We must use RabbitMQ.");
        var input =
                new Proposal.Input(
                        prompt,
                        Proposal.Style.AUTO,
                        new Proposal.Context("RETRIEVED", List.of(doc), "LEXICAL", 1L, null, base));
        var label =
                brief(input).options().entrySet().stream()
                        .filter(e -> e.getValue().startsWith("REPLACE_BROKER"))
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        var plan =
                validate(
                        input,
                        new Selection(label, "D1", "Benefit", "Risk", "Assumption"),
                        "test",
                        List.of());
        assertEquals(broker, plan.targetId());
        assertEquals(List.of(doc), plan.supportingEvidence());
        assertEquals(List.of("CONFLICTING_BROKER_REQUIREMENTS"), plan.warnings());
        assertThrows(
                PromptSchema.Invalid.class,
                () -> validate(input, new Selection(label, "D2", "", "", ""), "test", List.of()));
        assertThrows(
                NoMatchingChange.class,
                () -> validate(input, new Selection("C0", "", "", "", ""), "test", List.of()));
    }
}
