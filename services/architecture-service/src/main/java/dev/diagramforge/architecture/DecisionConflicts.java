package dev.diagramforge.architecture;

import static dev.diagramforge.architecture.ArchitectureDecision.Status.ACCEPTED;

import java.util.*;

/**
 * Conservative review triggers for the six supported patch intents. Never trust model warnings
 * alone.
 */
final class DecisionConflicts {
    record Conflict(UUID decisionId, String title, String explanation, String assumption) {}

    static List<Conflict> find(ArchitectureGraph graph, GraphPatch.Plan plan) {
        var target =
                graph.nodes().stream()
                        .filter(n -> n.id().equals(plan.targetId()))
                        .findFirst()
                        .orElseThrow();
        var results = new ArrayList<Conflict>();
        for (var d : graph.decisions()) {
            if (d.status() != ACCEPTED) continue;
            boolean related =
                    d.nodeIds().contains(target.id())
                            || plan.peerId() != null && d.nodeIds().contains(plan.peerId());
            if (!related
                    && !d.nodeIds().isEmpty()
                    && !plan.technology().equals("ALL")
                    && plan.action() != GraphPatch.Action.REPLACE_BROKER) continue;
            var text =
                    String.join(
                                    " ",
                                    d.title(),
                                    Objects.toString(d.decision(), ""),
                                    d.rationale(),
                                    Objects.toString(d.constraints(), ""))
                            .toLowerCase(Locale.ROOT);
            String reason =
                    switch (plan.action()) {
                        case REPLACE_BROKER ->
                                (related
                                                        && text.matches(
                                                                "(?s).*\\b(amqp|routing|work"
                                                                    + " queues?|broker"
                                                                    + " selection)\\b.*"))
                                                || text.contains("rabbitmq")
                                                || target.technology() != null
                                                        && !target.technology().isBlank()
                                                        && text.contains(
                                                                target.technology()
                                                                        .toLowerCase(Locale.ROOT))
                                        ? "Switching to Kafka changes the broker and client"
                                                + " protocol. Recheck routing, work queues and"
                                                + " delivery semantics."
                                        : null;
                        case REMOVE_DATABASE ->
                                related || text.contains("shared database")
                                        ? "Removing the database changes persistence ownership and"
                                                + " can invalidate shared transactions."
                                        : null;
                        case EXTRACT_AUTH ->
                                text.matches("(?s).*\\b(auth\\w*|credentials?|login|tokens?)\\b.*")
                                        ? "Extracting authentication changes the component"
                                                + " responsible for credentials and the trust"
                                                + " boundary."
                                        : null;
                        case ADD_CACHE ->
                                text.matches(
                                                "(?s).*\\b(cach\\w*|redis|valkey|strong"
                                                        + " consistency|stale reads)\\b.*")
                                        ? "A new cache changes freshness guarantees, invalidation"
                                                + " and storage assumptions."
                                        : null;
                        case CIRCUIT_BREAKER ->
                                text.matches(
                                                "(?s).*\\b(breakers?|fail.over|fail.fast|fallback|timeouts?)\\b.*")
                                        ? "An open circuit changes how calls fail and when fallback"
                                                + " is required."
                                        : null;
                        case RETRY_DLQ ->
                                text.matches(
                                                "(?s).*\\b(retr\\w*|dead.letter|dlq|idempot\\w*|delivery"
                                                    + " attempts?)\\b.*")
                                        ? "Changing redelivery and dead-letter behavior can change"
                                                + " processing attempts and duplicate handling."
                                        : null;
                    };
            if (reason != null)
                results.add(
                        new Conflict(
                                d.id(),
                                d.title(),
                                reason,
                                d.constraints() != null && !d.constraints().isBlank()
                                        ? d.constraints()
                                        : d.rationale()));
        }
        return List.copyOf(results);
    }
}
