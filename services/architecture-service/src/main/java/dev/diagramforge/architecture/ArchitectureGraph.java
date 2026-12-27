package dev.diagramforge.architecture;

import static dev.diagramforge.architecture.ArchitectureNode.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.util.*;

record ArchitectureGraph(
        @NotNull @Size(max = 100) List<@NotNull @Valid ArchitectureNode> nodes,
        @NotNull @Size(max = 300) List<@NotNull @Valid ArchitectureEdge> edges,
        @Size(max = 50) List<@NotNull @Valid Group> groups,
        @Valid Canvas canvas,
        @Size(max = 50) List<@NotNull @Valid ArchitectureDecision> decisions,
        @Size(max = 50) List<@NotNull @Valid ArchitectureProposal> proposals,
        @com.fasterxml.jackson.annotation.JsonInclude(
                        com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                @Valid
                Requirements requirements) {
    record Requirements(
            @Size(max = 32) List<@NotBlank @Size(max = 4000) String> functional,
            @Size(max = 32) List<@NotBlank @Size(max = 4000) String> nonFunctional) {
        Requirements {
            functional = frozen(functional);
            nonFunctional = frozen(nonFunctional);
        }
    }

    ArchitectureGraph(
            List<ArchitectureNode> nodes,
            List<ArchitectureEdge> edges,
            List<Group> groups,
            Canvas canvas,
            List<ArchitectureDecision> decisions,
            List<ArchitectureProposal> proposals) {
        this(nodes, edges, groups, canvas, decisions, proposals, null);
    }

    interface Element {
        UUID id();
    }

    record Group(
            @NotNull UUID id,
            @NotBlank @Size(max = 120) String name,
            @NotNull @Valid Position position,
            @NotNull @Valid Dimensions dimensions)
            implements Element {}

    record Canvas(
            @NotNull @Valid Position viewport,
            @NotNull @DecimalMin("0.05") @DecimalMax("8") Double zoom,
            @NotNull Layout layout) {}

    enum Layout {
        MANUAL,
        LEFT_TO_RIGHT,
        TOP_TO_BOTTOM
    }

    ArchitectureGraph {
        nodes = nodes == null ? null : frozen(nodes);
        edges = edges == null ? null : frozen(edges);
        groups = frozen(groups);
        decisions = frozen(decisions);
        proposals = frozen(proposals);
        if (canvas == null) canvas = new Canvas(new Position(0d, 0d), 1d, Layout.MANUAL);
    }

    static <T> List<T> frozen(List<T> values) {
        // Preserve null entries for field-level validation.
        return values == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(values));
    }

    static ArchitectureGraph empty() {
        return new ArchitectureGraph(List.of(), List.of(), null, null, null, null);
    }

    ArchitectureGraph withNodes(List<ArchitectureNode> updated) {
        return new ArchitectureGraph(
                updated, edges, groups, canvas, decisions, proposals, requirements);
    }

    ArchitectureGraph withEdges(List<ArchitectureEdge> updated) {
        return new ArchitectureGraph(
                nodes, updated, groups, canvas, decisions, proposals, requirements);
    }

    ArchitectureGraph withGroups(List<Group> updated) {
        return new ArchitectureGraph(
                nodes, edges, updated, canvas, decisions, proposals, requirements);
    }

    ArchitectureGraph withDecisions(List<ArchitectureDecision> updated) {
        return new ArchitectureGraph(
                nodes, edges, groups, canvas, updated, proposals, requirements);
    }

    Snapshots.Graph projection() {
        return new Snapshots.Graph(
                nodes.stream().map(n -> n.id().toString()).toList(),
                edges.stream()
                        .map(
                                e ->
                                        new Snapshots.Edge(
                                                e.sourceNodeId().toString(),
                                                e.targetNodeId().toString()))
                        .toList());
    }
}

@com.fasterxml.jackson.annotation.JsonInclude(
        com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
record ArchitectureDecision(
        @NotNull UUID id,
        @NotBlank @Size(max = 120) String title,
        @NotBlank @Size(max = 2000) String rationale,
        @NotNull Status status,
        @NotNull @Size(max = 100) List<@NotNull UUID> nodeIds,
        @com.fasterxml.jackson.annotation.JsonInclude(
                        com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
                @Size(max = 16)
                List<@NotNull @Valid EvidenceReference> evidenceReferences,
        @Size(max = 2000) String context,
        @Size(max = 2000) String decision,
        @Size(max = 2000) String alternatives,
        @Size(max = 2000) String benefits,
        @Size(max = 2000) String tradeOffs,
        @Size(max = 2000) String constraints,
        @Size(max = 50) List<@NotNull UUID> supersedes)
        implements ArchitectureGraph.Element {
    ArchitectureDecision(
            UUID id,
            String title,
            String rationale,
            Status status,
            List<UUID> nodeIds,
            List<EvidenceReference> refs) {
        this(id, title, rationale, status, nodeIds, refs, null, null, null, null, null, null, null);
    }

    ArchitectureDecision retire() {
        return new ArchitectureDecision(
                id,
                title,
                rationale,
                Status.SUPERSEDED,
                nodeIds,
                evidenceReferences,
                context,
                decision,
                alternatives,
                benefits,
                tradeOffs,
                constraints,
                supersedes);
    }

    String text() {
        return java.util.stream.Stream.of(
                        rationale,
                        context,
                        decision,
                        alternatives,
                        benefits,
                        tradeOffs,
                        constraints)
                .filter(Objects::nonNull)
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    ArchitectureDecision {
        if (supersedes != null) supersedes = ArchitectureGraph.frozen(supersedes);
        evidenceReferences = ArchitectureGraph.frozen(evidenceReferences);
        if (nodeIds != null) nodeIds = ArchitectureGraph.frozen(nodeIds);
    }

    enum Status {
        PROPOSED,
        ACCEPTED,
        REJECTED,
        SUPERSEDED
    }
}

record ArchitectureProposal(
        @NotNull UUID id,
        @NotBlank @Size(max = 2000) String summary,
        @NotNull Status status,
        @NotNull @Size(max = 100) List<@NotNull UUID> nodeIds)
        implements ArchitectureGraph.Element {
    ArchitectureProposal {
        if (nodeIds != null) nodeIds = ArchitectureGraph.frozen(nodeIds);
    }

    enum Status {
        OPEN,
        ACCEPTED,
        REJECTED
    }
}
