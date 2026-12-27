package dev.diagramforge.architecture;

import static dev.diagramforge.architecture.ArchitectureEdge.CommunicationType;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.Pattern;

@Component
class RequestFlows {
    enum Trigger {
        ALTERNATIVE,
        ON_FAILURE
    }

    record Interaction(
            @NotNull UUID edgeId,
            @NotBlank @Size(max = 120) String label,
            @Min(0) @Max(3600000) Integer assumedLatencyMs) {}

    record Branch(
            @NotBlank @Size(max = 80) String label,
            @NotNull Trigger trigger,
            @NotNull @Min(0) @Max(39) Integer atStep,
            @NotNull @Size(max = 40) List<@Valid @NotNull Interaction> steps) {}

    record Definition(
            @NotNull UUID versionId,
            @NotBlank @Size(max = 120) String name,
            @NotEmpty @Size(max = 40) List<@Valid @NotNull Interaction> steps,
            @NotNull @Size(max = 8) List<@Valid @NotNull Branch> branches) {}

    record Step(
            UUID edgeId,
            UUID from,
            UUID to,
            String protocol,
            CommunicationType communicationType,
            String label,
            Integer assumedLatencyMs,
            FailureSimulator.State state,
            String explanation) {}

    record Path(String label, Trigger trigger, Integer atStep, List<Step> steps) {}

    record Playback(UUID versionId, String basis, List<Path> paths, String mermaid) {}

    private final FailureSimulator simulator;

    RequestFlows(FailureSimulator simulator) {
        this.simulator = simulator;
    }

    Playback build(
            ArchitectureVersion version,
            Definition definition,
            FailureSimulator.Scenario scenario) {
        if (!version.id().equals(definition.versionId()))
            throw GraphErrors.invalid("WORKFLOW_VERSION_MISMATCH");
        var graph = version.graph();
        var edges = new HashMap<UUID, ArchitectureEdge>();
        for (var e : graph.edges()) edges.put(e.id(), e);
        var report =
                scenario == null
                        ? null
                        : simulator.compare(scenario, version, null).runs().getFirst();
        var effects = new HashMap<UUID, FailureSimulator.LinkEffect>();
        if (report != null) report.edges().forEach(e -> effects.put(e.id(), e));
        var paths = new ArrayList<Path>();
        var primary = walk(definition.steps(), null, edges, effects);
        paths.add(new Path("Main path", null, null, primary));
        var labels = new HashSet<String>();
        for (var branch : definition.branches()) {
            if (branch.atStep() >= primary.size()
                    || !labels.add(branch.label().strip().toLowerCase(Locale.ROOT))
                    || branch.trigger() == Trigger.ALTERNATIVE && branch.steps().isEmpty())
                throw GraphErrors.invalid("INVALID_WORKFLOW_BRANCH");
            UUID fork = primary.get(branch.atStep()).from();
            var content = new ArrayList<>(primary.subList(0, branch.atStep()));
            content.addAll(walk(branch.steps(), fork, edges, effects));
            paths.add(
                    new Path(
                            branch.label(),
                            branch.trigger(),
                            branch.atStep(),
                            List.copyOf(content)));
        }
        return new Playback(
                version.id(), "PROPOSED_WORKFLOW", List.copyOf(paths), sequence(graph, paths));
    }

    private static List<Step> walk(
            List<Interaction> interactions,
            UUID start,
            Map<UUID, ArchitectureEdge> edges,
            Map<UUID, FailureSimulator.LinkEffect> effects) {
        var output = new ArrayList<Step>();
        UUID expected = start;
        for (var item : interactions) {
            var edge = edges.get(item.edgeId());
            if (edge == null) throw GraphErrors.invalid("UNKNOWN_WORKFLOW_EDGE");
            if (expected != null && !expected.equals(edge.sourceNodeId()))
                throw GraphErrors.invalid("DISCONTIGUOUS_WORKFLOW");
            expected = edge.targetNodeId();
            var effect = effects.get(edge.id());
            output.add(
                    new Step(
                            edge.id(),
                            edge.sourceNodeId(),
                            edge.targetNodeId(),
                            edge.protocol(),
                            edge.communicationType(),
                            item.label(),
                            item.assumedLatencyMs(),
                            effect == null ? null : effect.state(),
                            effect == null ? null : effect.explanation()));
        }
        return List.copyOf(output);
    }

    private static String sequence(ArchitectureGraph graph, List<Path> paths) {
        var ids = new LinkedHashMap<UUID, String>();
        for (var path : paths)
            for (var step : path.steps()) {
                ids.computeIfAbsent(step.from(), ignored -> "P" + (ids.size() + 1));
                ids.computeIfAbsent(step.to(), ignored -> "P" + (ids.size() + 1));
            }
        var names = new HashMap<UUID, String>();
        graph.nodes().forEach(n -> names.put(n.id(), n.displayName()));
        var diagram = new StringBuilder("sequenceDiagram\n");
        ids.forEach(
                (id, alias) ->
                        diagram.append("    participant ")
                                .append(alias)
                                .append(" as ")
                                .append(plain(names.get(id)))
                                .append('\n'));
        List<Step> main = paths.getFirst().steps();
        int prefix =
                paths.size() == 1
                        ? main.size()
                        : paths.subList(1, paths.size()).stream()
                                .mapToInt(Path::atStep)
                                .min()
                                .orElse(0);
        append(diagram, main.subList(0, prefix), ids);
        if (paths.size() > 1) {
            diagram.append("    alt Main path\n");
            append(diagram, main.subList(prefix, main.size()), ids);
            for (var branch : paths.subList(1, paths.size())) {
                diagram.append("    else ")
                        .append(
                                branch.trigger() == Trigger.ON_FAILURE
                                        ? "Failure at step "
                                        : "Alternative at step ")
                        .append(branch.atStep() + 1)
                        .append(" - ")
                        .append(plain(branch.label()))
                        .append('\n');
                append(diagram, branch.steps().subList(prefix, branch.steps().size()), ids);
                if (branch.steps().size() == branch.atStep())
                    diagram.append("    Note over ")
                            .append(ids.get(main.get(branch.atStep()).from()))
                            .append(": ")
                            .append(plain(branch.label()))
                            .append('\n');
            }
            diagram.append("    end\n");
        }
        return diagram.toString();
    }

    private static void append(StringBuilder diagram, List<Step> steps, Map<UUID, String> ids) {
        for (var step : steps) {
            boolean async =
                    step.communicationType() == CommunicationType.ASYNCHRONOUS
                            || step.communicationType() == CommunicationType.EVENT_DRIVEN;
            diagram.append("    ")
                    .append(ids.get(step.from()))
                    .append(async ? "-)" : "->>")
                    .append(ids.get(step.to()))
                    .append(": ")
                    .append(plain(step.label()))
                    .append(" [")
                    .append(plain(step.protocol()))
                    .append("]");
            if (step.assumedLatencyMs() != null)
                diagram.append(" (assumption ").append(step.assumedLatencyMs()).append(" ms)");
            diagram.append('\n');
        }
    }

    private static final Pattern UNSAFE = Pattern.compile("[^\\p{L}\\p{N} _.,/-]+");

    private static String plain(String name) {
        String s = UNSAFE.matcher(name).replaceAll(" ").strip();
        return s.isEmpty() ? "Unnamed" : s.replaceAll("(?i)\\bend\\b", "(end)");
    }
}
