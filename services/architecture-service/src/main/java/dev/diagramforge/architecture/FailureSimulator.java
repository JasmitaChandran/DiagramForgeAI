package dev.diagramforge.architecture;

import static dev.diagramforge.architecture.ArchitectureEdge.FailureBehavior.*;
import static dev.diagramforge.architecture.DependencyGraph.*;
import static dev.diagramforge.architecture.FailureSimulator.Kind.*;
import static dev.diagramforge.architecture.FailureSimulator.State.*;

import jakarta.validation.constraints.*;

import org.springframework.stereotype.Component;

import java.util.*;

@Component
class FailureSimulator {
    // Escalation order. A confirmed block dominates uncertainty, which dominates a partial impact.
    enum State {
        OPERATIONAL,
        DEGRADED,
        UNKNOWN,
        UNAVAILABLE;

        State worst(State other) {
            return ordinal() >= other.ordinal() ? this : other;
        }
    }

    enum Kind {
        SERVICE_OUTAGE,
        DATABASE_OUTAGE,
        BROKER_OUTAGE,
        CACHE_OUTAGE,
        NETWORK_TIMEOUT,
        INCREASED_LATENCY,
        EXTERNAL_API_OUTAGE
    }

    enum Scope {
        COMPONENT,
        REPLICA
    }

    record Scenario(
            @NotNull Kind kind,
            @NotNull UUID targetId,
            Scope scope,
            @Min(1) @Max(3600000) Integer addedLatencyMs) {
        Scenario {
            if (scope == null) scope = Scope.COMPONENT;
        }

        boolean link() {
            return kind == NETWORK_TIMEOUT || kind == INCREASED_LATENCY;
        }

        boolean matches(DependencyGraph g) {
            if (link()) return g.edges.containsKey(targetId);
            var n = g.nodes.get(targetId);
            if (n == null) return false;
            return switch (kind) {
                case DATABASE_OUTAGE ->
                        n.componentType() == ArchitectureNode.ComponentType.DATABASE;
                case CACHE_OUTAGE -> n.componentType() == ArchitectureNode.ComponentType.CACHE;
                case BROKER_OUTAGE ->
                        n.componentType() == ArchitectureNode.ComponentType.MESSAGE_BROKER;
                case EXTERNAL_API_OUTAGE ->
                        n.componentType() == ArchitectureNode.ComponentType.EXTERNAL_API;
                case SERVICE_OUTAGE -> HealthRules.service(n);
                default -> false;
            };
        }
    }

    record Effect(
            UUID id, State state, String explanation, String recommendation, List<UUID> causes) {}

    record LinkEffect(
            UUID id,
            State state,
            UUID affectedNodeId,
            State impact,
            String explanation,
            String recommendation,
            List<String> recovery) {}

    record Workflow(String name, State state, List<UUID> elements) {}

    record Run(
            UUID versionId,
            boolean applicable,
            List<Effect> nodes,
            List<LinkEffect> edges,
            List<Workflow> workflows,
            int passes) {}

    record Comparison(Scenario scenario, List<Run> runs) {}

    Comparison compare(Scenario scenario, ArchitectureVersion primary, ArchitectureVersion other) {
        if ((scenario.kind == INCREASED_LATENCY) != (scenario.addedLatencyMs != null)
                || scenario.link() && scenario.scope == Scope.REPLICA)
            throw GraphErrors.invalid("INVALID_SCENARIO_PARAMETERS");
        var first = simulate(primary, scenario);
        if (!first.applicable) throw GraphErrors.invalid("INVALID_FAILURE_TARGET");
        if (other == null) return new Comparison(scenario, List.of(first));
        if (primary.id().equals(other.id())) throw GraphErrors.invalid("SAME_VERSION");
        return new Comparison(scenario, List.of(first, simulate(other, scenario)));
    }

    private Effect outage(ArchitectureNode target, Scope scope) {
        UUID id = target.id();
        if (scope == Scope.COMPONENT)
            return new Effect(
                    id,
                    UNAVAILABLE,
                    "The scenario removes the whole component, including all replicas.",
                    "Restore the component or fail over to an independent service.",
                    List.of());
        if (target.deployment() != null) {
            if (target.deployment().replicas() == 1)
                return new Effect(
                        id,
                        UNAVAILABLE,
                        "The only declared replica failed.",
                        "Replace it and verify readiness before routing traffic.",
                        List.of());
            if (target.availability() != null
                    && target.availability().redundancy() != ArchitectureNode.Redundancy.NONE)
                return new Effect(
                        id,
                        DEGRADED,
                        "One of "
                                + target.deployment().replicas()
                                + " replicas failed. The declared "
                                + (target.availability().redundancy()
                                                == ArchitectureNode.Redundancy.ACTIVE_ACTIVE
                                        ? "active-active"
                                        : "active-passive")
                                + " setup supports failover.",
                        "Verify failover, remaining capacity and replica synchronization.",
                        List.of());
        }
        return new Effect(
                id,
                UNKNOWN,
                "The model cannot establish whether another replica can take over.",
                "Declare replica count and redundant routing or failover mode.",
                List.of());
    }

    private State channel(ArchitectureEdge edge, Scenario fault, State dependency) {
        if (!fault.targetId.equals(edge.id())) return dependency;
        if (fault.kind == NETWORK_TIMEOUT) return UNAVAILABLE;
        var timeout = edge.timeoutMs();
        if (timeout == null)
            return dependency.worst(
                    Boolean.TRUE.equals(edge.facts().timeoutDisabled()) ? DEGRADED : UNKNOWN);
        if (fault.addedLatencyMs >= timeout) return UNAVAILABLE;
        var baseline = edge.facts().latencyMs();
        if (baseline == null) return dependency.worst(UNKNOWN);
        return dependency.worst(
                baseline + fault.addedLatencyMs >= timeout ? UNAVAILABLE : DEGRADED);
    }

    private record Response(State state, String explanation, String recommendation) {}

    private static final Response NORMAL =
            new Response(OPERATIONAL, "No disruption reaches this path.", "");

    private Response impact(ArchitectureEdge e, State state, State alternate, boolean delivery) {
        if (state == OPERATIONAL) return NORMAL;
        if (e.dependencyType() == ArchitectureEdge.DependencyType.OPTIONAL)
            return new Response(
                    DEGRADED,
                    "The dependency is optional. The dependent feature may be impaired.",
                    "Bypass the optional feature and monitor recovery.");
        if (Boolean.TRUE.equals(e.facts().cachedData()))
            return new Response(
                    DEGRADED,
                    "A usable cached response is declared.",
                    "Enforce a freshness limit and refresh when the dependency recovers.");
        if (alternate == OPERATIONAL || alternate == DEGRADED)
            return new Response(
                    DEGRADED,
                    "The alternative link can carry requests with reduced capacity.",
                    "Check the alternate route and reserve capacity.");
        if (e.failureBehavior() == DEGRADE)
            return new Response(
                    DEGRADED,
                    "The caller explicitly supports reduced functionality.",
                    "Check the degraded response and notify affected users.");
        if (state == DEGRADED)
            return new Response(
                    DEGRADED,
                    "The dependency still serves requests with reduced performance.",
                    "Monitor latency and capacity against the caller budget.");
        if (delivery)
            return new Response(
                    state == UNKNOWN ? UNKNOWN : DEGRADED,
                    "Incoming event delivery is disrupted. Consumer processing may lag.",
                    "Monitor consumer lag and replay retained events.");
        if (async(e) && Boolean.TRUE.equals(e.facts().transactionalOutbox()))
            return new Response(
                    DEGRADED,
                    "The transactional outbox can retain messages for later publication.",
                    "Monitor pending rows and replay idempotently after recovery.");
        if (alternate == UNKNOWN || state == UNKNOWN)
            return new Response(
                    UNKNOWN,
                    "The dependency or its alternate path has uncertain availability.",
                    "Verify the dependency budget and alternative capacity.");
        if (e.failureBehavior() == FALLBACK && alternate == null)
            return new Response(
                    UNKNOWN,
                    "Fallback is declared without a verified path or cache.",
                    "Record an alternate route or usable cached response.");
        if (async(e)) {
            if (e.facts().transactionalOutbox() == null)
                return new Response(
                        UNKNOWN,
                        "Delivery is unavailable. Producer buffering is unspecified.",
                        "Confirm durable buffering and whether publication blocks the request.");
            if (e.failureBehavior() == DEAD_LETTER)
                return new Response(
                        UNKNOWN,
                        "Dead lettering cannot guarantee publication while delivery is"
                                + " unavailable.",
                        "Check broker reachability and provide an independent durable handoff.");
        }
        return new Response(
                UNAVAILABLE,
                "The required path cannot complete and no usable fallback is modeled.",
                "Restore the dependency or provide a tested alternative for this operation.");
    }

    private static List<String> recovery(ArchitectureEdge e) {
        var notes = new ArrayList<String>();
        if (e.retryPolicy() != null && e.retryPolicy().maxAttempts() > 1) {
            var policy = e.retryPolicy();
            notes.add(
                    policy.maxAttempts()
                            + " attempts with "
                            + policy.backoffMs()
                            + " ms backoff. A persistent fault exhausts them."
                            + (Boolean.TRUE.equals(e.facts().idempotent())
                                    ? ""
                                    : " Confirm replay safety."));
            if (e.timeoutMs() != null)
                notes.add(
                        "Configured timeout and backoff budget up to "
                                + ((long) e.timeoutMs() * policy.maxAttempts()
                                        + (long) policy.backoffMs() * (policy.maxAttempts() - 1))
                                + " ms before other limits.");
        }
        if (e.circuitBreaker() != null)
            notes.add(
                    "The breaker may fail fast at "
                            + e.circuitBreaker().failureRatePercent()
                            + "% errors for "
                            + e.circuitBreaker().openIntervalMs()
                            + " ms. Verify recovery probes.");
        if (e.deadLetterQueue() != null)
            notes.add(
                    "Inspect the dead-letter queue for exhausted deliveries when the broker is"
                            + " available.");
        if (e.facts().alternativeEdgeId() != null)
            notes.add("Check failover to the configured alternative dependency.");
        if (Boolean.TRUE.equals(e.facts().cachedData()))
            notes.add("Serve the cached response within its freshness budget.");
        if (Boolean.TRUE.equals(e.facts().transactionalOutbox()))
            notes.add("Drain the outbox once publishing resumes.");
        return notes;
    }

    // Broker-to-consumer event links describe incoming deliveries. Other links point to the
    // provider.
    private boolean delivery(DependencyGraph g, ArchitectureEdge e) {
        return async(e)
                && g.nodes.get(e.sourceNodeId()).componentType()
                        == ArchitectureNode.ComponentType.MESSAGE_BROKER;
    }

    private State linkState(
            DependencyGraph g, ArchitectureEdge e, Scenario fault, Map<UUID, State> states) {
        return channel(e, fault, states.get(delivery(g, e) ? e.sourceNodeId() : e.targetNodeId()));
    }

    private Run simulate(ArchitectureVersion version, Scenario fault) {
        var g = new DependencyGraph(version.graph());
        if (!fault.matches(g))
            return new Run(version.id(), false, List.of(), List.of(), List.of(), 0);
        var states = new LinkedHashMap<UUID, State>();
        g.nodes.keySet().forEach(id -> states.put(id, OPERATIONAL));
        Effect root = fault.link() ? null : outage(g.nodes.get(fault.targetId), fault.scope);
        if (root != null) states.put(root.id, root.state);
        // Monotone synchronous rounds. A node can escalate at most three times.
        int passes = 0;
        List<LinkEffect> links = new ArrayList<>();
        while (true) {
            if (++passes > 3 * states.size() + 1)
                throw new IllegalStateException("Propagation bound exceeded");
            var next = new LinkedHashMap<>(states);
            links.clear();
            for (var e : g.edges.values()) {
                boolean consumer = delivery(g, e);
                UUID affected = consumer ? e.targetNodeId() : e.sourceNodeId();
                State raw = linkState(g, e, fault, states);
                var alternative = g.edges.get(e.facts().alternativeEdgeId());
                var alternate =
                        alternative == null ? null : linkState(g, alternative, fault, states);
                var response = impact(e, raw, alternate, consumer);
                next.merge(affected, response.state, State::worst);
                String reason = response.explanation;
                if (e.id().equals(fault.targetId)) {
                    reason =
                            (fault.kind == NETWORK_TIMEOUT
                                            ? "Network timeout on every attempt. "
                                            : "Added "
                                                    + fault.addedLatencyMs
                                                    + " ms. Baseline "
                                                    + (e.facts().latencyMs() == null
                                                            ? "unknown"
                                                            : e.facts().latencyMs() + " ms")
                                                    + ", timeout "
                                                    + (e.timeoutMs() == null
                                                            ? "unspecified"
                                                            : e.timeoutMs() + " ms")
                                                    + ". ")
                                    + reason;
                }
                links.add(
                        new LinkEffect(
                                e.id(),
                                raw,
                                affected,
                                response.state,
                                reason,
                                response.recommendation,
                                raw == OPERATIONAL ? List.of() : recovery(e)));
            }
            if (states.equals(next)) break;
            states.putAll(next);
        }
        var nodes = new ArrayList<Effect>();
        var workflows = new LinkedHashMap<String, Workflow>();
        for (var entry : states.entrySet()) {
            var id = entry.getKey();
            var state = entry.getValue();
            var causes =
                    links.stream()
                            .filter(l -> l.affectedNodeId.equals(id) && l.impact != OPERATIONAL)
                            .toList();
            if (root != null && root.id.equals(id) && root.state == state) nodes.add(root);
            else {
                var worst = causes.stream().filter(l -> l.impact == state).findFirst();
                nodes.add(
                        new Effect(
                                id,
                                state,
                                worst.map(LinkEffect::explanation)
                                        .orElse("No modeled path propagates this disruption here."),
                                worst.map(LinkEffect::recommendation).orElse(""),
                                causes.stream().map(LinkEffect::id).toList()));
            }
            workflow(workflows, setting(g.nodes.get(id), "workflow"), state, id);
        }
        for (var link : links) {
            // A workflow cannot originate at a failed caller even if its provider remains healthy.
            State impact = link.impact;
            if (root != null && root.id.equals(link.affectedNodeId))
                impact = impact.worst(root.state);
            workflow(workflows, g.edges.get(link.id).facts().workflow(), impact, link.id);
        }
        return new Run(version.id(), true, nodes, links, List.copyOf(workflows.values()), passes);
    }

    private static void workflow(
            Map<String, Workflow> workflows, String label, State state, UUID element) {
        if (label == null || label.isBlank()) return;
        String name = label.strip();
        var current =
                workflows.getOrDefault(name, new Workflow(name, OPERATIONAL, new ArrayList<>()));
        current.elements.add(element);
        workflows.put(name, new Workflow(name, state.worst(current.state), current.elements));
    }
}
