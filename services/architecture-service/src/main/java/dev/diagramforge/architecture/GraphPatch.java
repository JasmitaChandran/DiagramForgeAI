package dev.diagramforge.architecture;

import static dev.diagramforge.architecture.GraphPatch.Type.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.*;

record GraphPatch(UUID id, Plan plan, List<Operation> operations) {
    enum Type {
        ADD_NODE,
        REMOVE_NODE,
        UPDATE_NODE,
        ADD_EDGE,
        REMOVE_EDGE,
        UPDATE_EDGE,
        ADD_DECISION,
        UPDATE_DECISION
    }

    enum Action {
        ADD_CACHE,
        REPLACE_BROKER,
        EXTRACT_AUTH,
        RETRY_DLQ,
        REMOVE_DATABASE,
        CIRCUIT_BREAKER
    }

    record Evidence(
            @NotNull UUID documentId,
            @NotNull UUID chunkId,
            @NotBlank String documentRevision,
            @NotBlank String title,
            String section,
            Integer page,
            @NotBlank @Size(max = 224) String excerpt,
            String key,
            String filename,
            double score) {}

    record Plan(
            @NotNull UUID architectureId,
            @NotNull UUID baseVersionId,
            @Min(0) long baseRevision,
            @NotBlank @Size(max = 1000) String requestedChange,
            @NotNull Action action,
            @NotNull UUID targetId,
            UUID peerId,
            @NotNull String technology,
            @Min(1) @Max(9) int retries,
            @NotEmpty List<@NotBlank @Size(max = 350) String> expectedBenefits,
            @NotEmpty List<@NotBlank @Size(max = 350) String> potentialRisks,
            @NotEmpty List<@NotBlank @Size(max = 350) String> newAssumptions,
            @NotNull @Size(max = 5) List<@NotNull @Valid Evidence> supportingEvidence,
            @NotBlank String retrievalStatus,
            @NotNull List<String> warnings,
            @NotBlank String model,
            @Pattern(regexp = "v3|v5") @NotNull String promptVersion,
            @NotEmpty List<JsonNode> calls) {
        List<EvidenceReference> references() {
            return supportingEvidence.stream()
                    .map(
                            s ->
                                    new EvidenceReference(
                                            UUID.randomUUID(),
                                            s.documentId,
                                            s.documentRevision,
                                            s.chunkId.toString()))
                    .toList();
        }
    }

    // ADD carries an element. UPDATE carries only the changed fields. REMOVE never cascades.
    record Operation(
            UUID id, Type type, UUID targetId, JsonNode value, String explanation, String bundle) {}

    static GraphErrors.Invalid invalid(String code) {
        return GraphErrors.invalid(code);
    }

    @Component
    static class Engine {
        private final GraphValidator validator;
        private final ObjectMapper json;

        Engine(GraphValidator validator, ObjectMapper json) {
            this.validator = validator;
            this.json = json;
        }

        ArchitectureGraph apply(ArchitectureGraph base, GraphPatch patch, List<UUID> selection) {
            var ids = new HashSet<>(selection);
            if (ids.isEmpty() || ids.size() != selection.size()) throw invalid("INVALID_SELECTION");
            var bundles = new HashSet<String>();
            var targets = new HashSet<UUID>();
            for (var op : patch.operations) if (ids.contains(op.id)) bundles.add(op.bundle);
            if (bundles.contains("decision") && ids.size() != patch.operations.size())
                throw invalid("DECISION_REQUIRES_ALL_CHANGES");
            var nodes = new ArrayList<>(base.nodes());
            var edges = new ArrayList<>(base.edges());
            var decisions = new ArrayList<>(base.decisions());
            for (var op : patch.operations) {
                if (!ids.remove(op.id)) {
                    if (bundles.contains(op.bundle)) throw invalid("DEPENDENT_OPERATIONS_REQUIRED");
                    continue;
                }
                if (!targets.add(op.targetId)) throw invalid("DUPLICATE_OPERATION_TARGET");
                switch (op.type) {
                    case ADD_NODE, UPDATE_NODE, REMOVE_NODE ->
                            edit(nodes, op, ArchitectureNode.class);
                    case ADD_EDGE, UPDATE_EDGE, REMOVE_EDGE ->
                            edit(edges, op, ArchitectureEdge.class);
                    case ADD_DECISION, UPDATE_DECISION ->
                            edit(decisions, op, ArchitectureDecision.class);
                }
            }
            if (!ids.isEmpty()) throw invalid("UNKNOWN_OPERATION");
            var graph =
                    new ArchitectureGraph(
                            nodes,
                            edges,
                            base.groups(),
                            base.canvas(),
                            decisions,
                            base.proposals(),
                            base.requirements());
            var report = validator.inspect(graph);
            if (!report.valid()) throw new GraphErrors.Invalid(report);
            return graph;
        }

        private <T extends ArchitectureGraph.Element> void edit(
                List<T> items, Operation op, Class<T> type) {
            T old = items.stream().filter(e -> e.id().equals(op.targetId)).findFirst().orElse(null);
            boolean add = op.type == ADD_NODE || op.type == ADD_EDGE || op.type == ADD_DECISION;
            if (add != (old == null)) throw invalid("INVALID_OPERATION_TARGET");
            if (op.type == REMOVE_NODE || op.type == REMOVE_EDGE) {
                if (op.value != null && !op.value.isNull()) throw invalid("INVALID_REMOVAL");
                items.remove(old);
                return;
            }
            if (op.value == null || !op.value.isObject()) throw invalid("INVALID_PATCH_BODY");
            JsonNode candidate = op.value;
            if (!add) {
                if (candidate.has("id")) throw invalid("IMMUTABLE_IDENTIFIER");
                ObjectNode merged = json.valueToTree(old);
                for (var field : candidate.properties())
                    merged.set(field.getKey(), field.getValue());
                candidate = merged;
            }
            T value;
            try {
                value = json.treeToValue(candidate, type);
            } catch (RuntimeException invalid) {
                throw invalid("INVALID_PATCH_BODY");
            }
            if (!op.targetId.equals(value.id()) || value.equals(old))
                throw invalid("INVALID_OR_EMPTY_UPDATE");
            if (add) items.add(value);
            else items.set(items.indexOf(old), value);
        }
    }
}
