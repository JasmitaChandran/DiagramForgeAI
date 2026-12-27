package dev.diagramforge.architecture;

import static dev.diagramforge.architecture.ArchitectureEdge.CommunicationType.*;
import static dev.diagramforge.architecture.ArchitectureEdge.DependencyType.*;
import static dev.diagramforge.architecture.ArchitectureEdge.FailureBehavior.*;
import static dev.diagramforge.architecture.ArchitectureNode.ComponentType.*;
import static dev.diagramforge.architecture.DependencyGraph.*;
import static dev.diagramforge.architecture.HealthRule.*;
import static dev.diagramforge.architecture.HealthRule.Category.*;
import static dev.diagramforge.architecture.HealthRule.Severity.*;
import static dev.diagramforge.architecture.HealthRule.Status.*;

import java.util.*;
import java.util.function.*;

final class HealthRules {
    private static final List<Style> ALL = List.of(Style.values());
    private static final List<Style> DISTRIBUTED =
            ALL.stream().filter(s -> s != Style.MONOLITH && s != Style.MODULAR_MONOLITH).toList();
    private static final Check OK = new Check(PASS, List.of(), List.of(), "");

    private static HealthRule rule(
            String id,
            String name,
            String description,
            Severity severity,
            Category category,
            List<Style> styles,
            int weight,
            String action,
            Function<Context, List<Check>> logic) {
        return new Strategy(
                new Definition(
                        id, name, description, severity, category, styles, "1.0", weight, action),
                logic);
    }

    private static Function<Context, List<Check>> links(
            Predicate<ArchitectureEdge> include, Function<ArchitectureEdge, Check> test) {
        return c -> c.graph().edges.values().stream().filter(include).map(test).toList();
    }

    private static Check edge(ArchitectureEdge e, Status status, String why) {
        return new Check(status, List.of(e.sourceNodeId(), e.targetNodeId()), List.of(e.id()), why);
    }

    private static Check node(ArchitectureNode n, Status status, String why) {
        return new Check(status, List.of(n.id()), List.of(), why);
    }

    static boolean service(ArchitectureNode n) {
        return switch (n.componentType()) {
            case API_GATEWAY,
                    AUTH_SERVICE,
                    MICROSERVICE,
                    WORKER,
                    LOAD_BALANCER,
                    CONTAINER,
                    CUSTOM ->
                    true;
            default -> false;
        };
    }

    static List<HealthRule> catalog() {
        return List.of(
                rule(
                        "SYNC_CYCLE",
                        "Synchronous cycles",
                        "Find strongly connected groups of blocking service calls, including self"
                                + " loops.",
                        HIGH,
                        COUPLING,
                        ALL,
                        9,
                        "Check call direction and move a nonessential step to an event or separate"
                                + " coordinator.",
                        HealthRules::cycles),
                rule(
                        "SHARED_DB",
                        "Shared database access",
                        "Identify multiple microservices connected to the same logical database.",
                        MEDIUM,
                        COUPLING,
                        DISTRIBUTED,
                        6,
                        "Confirm schema and write ownership. A reporting replica or isolated"
                                + " schemas may justify shared access.",
                        HealthRules::shared),
                rule(
                        "SINGLE_POINT",
                        "Single points of failure",
                        "Inspect required dependencies and gateways for an explicit single instance"
                                + " or lack of redundancy.",
                        HIGH,
                        RELIABILITY,
                        ALL,
                        10,
                        "Check availability needs and independent failure domains. Model tested"
                                + " failover where warranted.",
                        HealthRules::singlePoints),
                rule(
                        "ENTRY_AUTH",
                        "Entry point authentication",
                        "Review gateways, client-facing services and declared entry points. Public"
                                + " routes can be intentional.",
                        HIGH,
                        SECURITY,
                        ALL,
                        10,
                        "Record authentication at the trusted boundary, or explicitly document"
                                + " intended public access.",
                        HealthRules::entry),
                rule(
                        "TIMEOUT",
                        "Missing timeouts",
                        "Check blocking calls for a finite time budget.",
                        HIGH,
                        RELIABILITY,
                        ALL,
                        8,
                        "Record a deadline that fits the upstream budget. Include transport"
                                + " defaults if relied on.",
                        links(
                                e -> !async(e),
                                e ->
                                        e.timeoutMs() != null
                                                ? OK
                                                : Boolean.TRUE.equals(e.facts().timeoutDisabled())
                                                        ? edge(
                                                                e,
                                                                REVIEW,
                                                                "The caller explicitly disables its"
                                                                        + " timeout.")
                                                        : edge(
                                                                e,
                                                                UNKNOWN,
                                                                "No timeout value is recorded. A"
                                                                        + " transport default may"
                                                                        + " exist."))),
                rule(
                        "RETRY",
                        "Missing retry policies",
                        "Review recovery on required idempotent calls and asynchronous delivery.",
                        MEDIUM,
                        RELIABILITY,
                        ALL,
                        5,
                        "Consider bounded retries with backoff for transient errors when replay is"
                                + " safe. Check for retries at other layers.",
                        links(
                                e ->
                                        e.dependencyType() == REQUIRED
                                                && (async(e)
                                                        || Boolean.TRUE.equals(
                                                                e.facts().idempotent())),
                                e ->
                                        e.retryPolicy() == null
                                                ? edge(
                                                        e,
                                                        UNKNOWN,
                                                        "Retry policy is missing from this model.")
                                                : e.retryPolicy().maxAttempts() == 1
                                                        ? edge(
                                                                e,
                                                                REVIEW,
                                                                "Only the initial attempt is"
                                                                    + " allowed. Check whether"
                                                                    + " intentional fail-fast"
                                                                    + " behavior meets the recovery"
                                                                    + " goal.")
                                                        : OK)),
                rule(
                        "REPLAY",
                        "Unsafe retries",
                        "Check replay safety when more than one attempt is possible.",
                        HIGH,
                        RELIABILITY,
                        ALL,
                        9,
                        "Use idempotency keys or deduplication, or disable automatic replay of"
                                + " non-idempotent operations.",
                        links(
                                e -> e.retryPolicy() != null && e.retryPolicy().maxAttempts() > 1,
                                e ->
                                        e.facts().idempotent() == null
                                                ? edge(
                                                        e,
                                                        UNKNOWN,
                                                        "Idempotency is unspecified for a retried"
                                                                + " operation.")
                                                : e.facts().idempotent()
                                                        ? OK
                                                        : edge(
                                                                e,
                                                                REVIEW,
                                                                "Replaying this non-idempotent"
                                                                        + " operation may duplicate"
                                                                        + " side effects."))),
                rule(
                        "DLQ",
                        "Dead-letter handling",
                        "Check required asynchronous links for isolation of failed deliveries.",
                        MEDIUM,
                        RELIABILITY,
                        ALL,
                        6,
                        "Record a dead-letter queue or verify another recovery mechanism for poison"
                                + " messages.",
                        links(
                                e -> async(e) && e.dependencyType() == REQUIRED,
                                e ->
                                        e.deadLetterQueue() != null
                                                ? OK
                                                : e.failureBehavior() == DEAD_LETTER
                                                        ? edge(
                                                                e,
                                                                UNKNOWN,
                                                                "Dead lettering is selected but its"
                                                                        + " destination is"
                                                                        + " unspecified.")
                                                        : edge(
                                                                e,
                                                                REVIEW,
                                                                "No dead-letter path is modeled for"
                                                                    + " required delivery. Check"
                                                                    + " broker-level policies."))),
                rule(
                        "SYNC_CHAIN",
                        "Critical synchronous chains",
                        "Find the longest chain of required high or critical synchronous calls"
                                + " across distinct tiers.",
                        HIGH,
                        RELIABILITY,
                        ALL,
                        8,
                        "Check the cumulative latency and timeout budget. Consider decoupling"
                                + " independent work.",
                        HealthRules::chain),
                rule(
                        "FAN_OUT",
                        "Service coupling",
                        "Count distinct outbound dependencies per application service.",
                        MEDIUM,
                        SCALABILITY,
                        ALL,
                        6,
                        "Check connection pool size and fan-out concurrency. Aggregation services"
                                + " may have a higher limit.",
                        HealthRules::fanOut),
                rule(
                        "FALLBACK",
                        "Fallback behavior",
                        "Check critical required blocking calls for explicit degradation or"
                                + " fallback.",
                        MEDIUM,
                        RELIABILITY,
                        ALL,
                        5,
                        "Consider a safe degraded mode. Keep fail-closed behavior for"
                                + " security-sensitive operations.",
                        links(
                                e -> critical(e) && !async(e),
                                e ->
                                        e.failureBehavior() == FAIL_FAST
                                                        && e.facts().alternativeEdgeId() == null
                                                        && !Boolean.TRUE.equals(
                                                                e.facts().cachedData())
                                                ? edge(
                                                        e,
                                                        REVIEW,
                                                        "This critical dependency fails fast"
                                                                + " without a modeled alternative.")
                                                : OK)),
                rule(
                        "TELEMETRY",
                        "Observability metadata",
                        "Check application components for a declared observability policy.",
                        MEDIUM,
                        OBSERVABILITY,
                        ALL,
                        6,
                        "Record whether telemetry is enabled and verify correlation, error rates"
                                + " and alerts.",
                        c ->
                                c.graph().nodes.values().stream()
                                        .filter(HealthRules::service)
                                        .map(
                                                n ->
                                                        switch (setting(n, "observability")
                                                                .toUpperCase(Locale.ROOT)) {
                                                            case "ENABLED" -> OK;
                                                            case "DISABLED" ->
                                                                    node(
                                                                            n,
                                                                            REVIEW,
                                                                            "Telemetry is"
                                                                                    + " explicitly"
                                                                                    + " disabled.");
                                                            default ->
                                                                    node(
                                                                            n,
                                                                            UNKNOWN,
                                                                            "Observability metadata"
                                                                                + " is missing or"
                                                                                + " unrecognized.");
                                                        })
                                        .toList()),
                rule(
                        "TRANSPORT",
                        "Transport protection",
                        "Use explicit encryption metadata or an unambiguous secure protocol.",
                        HIGH,
                        SECURITY,
                        ALL,
                        9,
                        "Check the complete trust boundary and record transport protection,"
                                + " including service mesh encryption.",
                        links(e -> true, HealthRules::transport)),
                rule(
                        "FRAGMENTS",
                        "Service fragmentation",
                        "Look for several microservices with a single responsibility and a single"
                                + " synchronous neighbor.",
                        LOW,
                        MAINTAINABILITY,
                        DISTRIBUTED,
                        4,
                        "Compare change cadence, team ownership and scaling needs before"
                                + " consolidating small services.",
                        HealthRules::fragments),
                rule(
                        "ISOLATION",
                        "Isolated components",
                        "Check nodes for incident connections to other components.",
                        LOW,
                        MAINTAINABILITY,
                        ALL,
                        3,
                        "Document independent components or add omitted links. Separate subsystems"
                                + " may be intentional.",
                        c ->
                                c.graph().nodes.values().stream()
                                        .map(
                                                n ->
                                                        c.graph().incoming.get(n.id()).stream()
                                                                                .allMatch(
                                                                                        e ->
                                                                                                e.sourceNodeId()
                                                                                                        .equals(
                                                                                                                n
                                                                                                                        .id()))
                                                                        && c
                                                                                .graph()
                                                                                .outgoing
                                                                                .get(n.id())
                                                                                .stream()
                                                                                .allMatch(
                                                                                        e ->
                                                                                                e.targetNodeId()
                                                                                                        .equals(
                                                                                                                n
                                                                                                                        .id()))
                                                                ? node(
                                                                        n,
                                                                        REVIEW,
                                                                        "This component has no"
                                                                                + " links to other"
                                                                                + " components.")
                                                                : OK)
                                        .toList()));
    }

    private static Check transport(ArchitectureEdge e) {
        Boolean secure = e.facts().encrypted();
        if (secure == null)
            secure =
                    switch (e.protocol().strip().toUpperCase(Locale.ROOT)) {
                        case "HTTPS", "WSS", "TLS", "MTLS", "AMQPS", "GRPCS", "SSH" -> Boolean.TRUE;
                        default -> null;
                    };
        if (secure != null)
            return secure ? OK : edge(e, REVIEW, "The connection is marked unencrypted.");
        return switch (e.protocol().strip().toUpperCase(Locale.ROOT)) {
            case "HTTP", "WS", "FTP", "TELNET" ->
                    edge(
                            e,
                            REVIEW,
                            "A plaintext protocol is shown. Confirm whether a separate encrypted"
                                    + " tunnel protects it.");
            default -> edge(e, UNKNOWN, "The protocol alone does not establish encryption.");
        };
    }

    private static List<Check> cycles(Context c) {
        var g = c.graph();
        var checks = new ArrayList<Check>();
        for (var group : g.components(e -> e.communicationType() == SYNCHRONOUS)) {
            var set = new HashSet<>(group);
            List<UUID> links = new ArrayList<>();
            boolean applicable = false;
            for (var id : group)
                for (var e : g.outgoing.get(id))
                    if (e.communicationType() == SYNCHRONOUS) {
                        applicable = true;
                        if (set.contains(e.targetNodeId())) links.add(e.id());
                    }
            if (applicable)
                checks.add(
                        links.isEmpty()
                                ? OK
                                : new Check(
                                        REVIEW,
                                        group,
                                        links,
                                        "Synchronous calls return to their starting component."
                                                + " Nested calls can amplify timeouts."));
        }
        return checks;
    }

    private static List<Check> shared(Context c) {
        var g = c.graph();
        var checks = new ArrayList<Check>();
        for (var n : g.nodes.values())
            if (n.componentType() == DATABASE) {
                var services = new LinkedHashSet<UUID>();
                var links = new ArrayList<UUID>();
                for (var e : g.incoming.get(n.id()))
                    if (g.nodes.get(e.sourceNodeId()).componentType() == MICROSERVICE) {
                        services.add(e.sourceNodeId());
                        links.add(e.id());
                    }
                if (services.isEmpty()) continue;
                if (services.size() == 1) {
                    checks.add(OK);
                    continue;
                }
                services.add(n.id());
                checks.add(
                        new Check(
                                REVIEW,
                                List.copyOf(services),
                                links,
                                "Several microservices access this store. This suggests possible"
                                    + " shared ownership, but reads alone cannot establish write"
                                    + " ownership."));
            }
        return checks;
    }

    private static List<Check> singlePoints(Context c) {
        var g = c.graph();
        var checks = new ArrayList<Check>();
        for (var n : g.nodes.values()) {
            if (n.componentType() != API_GATEWAY
                    && g.incoming.get(n.id()).stream()
                            .noneMatch(
                                    e ->
                                            e.dependencyType() == REQUIRED
                                                    && e.facts().alternativeEdgeId() == null
                                                    && e.failureBehavior() == FAIL_FAST)) continue;
            if (n.deployment() != null && n.deployment().replicas() == 1
                    || n.availability() != null
                            && n.availability().redundancy() == ArchitectureNode.Redundancy.NONE)
                checks.add(
                        node(
                                n,
                                REVIEW,
                                "A required component has one replica or explicitly declares no"
                                        + " redundancy."));
            else if (n.deployment() == null || n.availability() == null)
                checks.add(node(n, UNKNOWN, "Replica count or failover mode is unspecified."));
            else checks.add(OK);
        }
        return checks;
    }

    private static List<Check> entry(Context c) {
        var g = c.graph();
        var result = new ArrayList<Check>();
        for (var n : g.nodes.values()) {
            String auth = setting(n, "authentication").toUpperCase(Locale.ROOT);
            if (n.componentType() != API_GATEWAY
                    && auth.isEmpty()
                    && g.incoming.get(n.id()).stream()
                            .noneMatch(
                                    e -> g.nodes.get(e.sourceNodeId()).componentType() == CLIENT))
                continue;
            if (auth.equals("PUBLIC")) continue;
            result.add(
                    switch (auth) {
                        case "ENFORCED" -> OK;
                        case "MISSING" ->
                                node(
                                        n,
                                        REVIEW,
                                        "This entry point is marked as requiring authentication"
                                                + " without enforcement.");
                        default ->
                                node(
                                        n,
                                        UNKNOWN,
                                        "Entry point authentication and public-access intent are"
                                                + " unspecified.");
                    });
        }
        return result;
    }

    private static List<Check> chain(Context c) {
        var path = c.graph().longestChain(e -> e.communicationType() == SYNCHRONOUS && critical(e));
        if (path.isEmpty()) return List.of();
        if (path.size() < c.settings().chainLength()) return List.of(OK);
        var ids = new LinkedHashSet<UUID>();
        for (var e : path) {
            ids.add(e.sourceNodeId());
            ids.add(e.targetNodeId());
        }
        return List.of(
                new Check(
                        REVIEW,
                        List.copyOf(ids),
                        path.stream().map(ArchitectureEdge::id).toList(),
                        "A required chain spans "
                                + path.size()
                                + " critical calls between tiers. Each hop contributes to the"
                                + " request budget."));
    }

    private static List<Check> fanOut(Context c) {
        var checks = new ArrayList<Check>();
        for (var n : c.graph().nodes.values())
            if (service(n)) {
                var links = c.graph().outgoing.get(n.id());
                long count = links.stream().map(ArchitectureEdge::targetNodeId).distinct().count();
                checks.add(
                        count <= c.settings().maxFanOut()
                                ? OK
                                : new Check(
                                        REVIEW,
                                        List.of(n.id()),
                                        links.stream().map(ArchitectureEdge::id).toList(),
                                        "This component calls "
                                                + count
                                                + " distinct dependencies, above the configured"
                                                + " limit of "
                                                + c.settings().maxFanOut()
                                                + "."));
            }
        return checks;
    }

    private static List<Check> fragments(Context c) {
        var g = c.graph();
        var services =
                g.nodes.values().stream().filter(n -> n.componentType() == MICROSERVICE).toList();
        if (services.size() < c.settings().fragmentCount()) return List.of();
        var small = new ArrayList<UUID>();
        var missing = new ArrayList<UUID>();
        for (var n : services) {
            var neighbors = new HashSet<UUID>();
            for (var e : g.incoming.get(n.id()))
                if (e.communicationType() == SYNCHRONOUS) neighbors.add(e.sourceNodeId());
            for (var e : g.outgoing.get(n.id()))
                if (e.communicationType() == SYNCHRONOUS) neighbors.add(e.targetNodeId());
            neighbors.remove(n.id());
            if (neighbors.size() != 1) continue;
            if (n.responsibilities() == null || n.responsibilities().isEmpty()) missing.add(n.id());
            else if (n.responsibilities().size() == 1) small.add(n.id());
        }
        int min = c.settings().fragmentCount();
        if (small.size() >= min)
            return List.of(
                    new Check(
                            REVIEW,
                            small,
                            List.of(),
                            "Several leaf services each declare a single responsibility. Check"
                                    + " whether deployment overhead is justified."));
        if (small.size() + missing.size() >= min)
            return List.of(
                    new Check(
                            UNKNOWN,
                            missing,
                            List.of(),
                            "Responsibilities are missing for possible leaf services."));
        return List.of(OK);
    }
}
