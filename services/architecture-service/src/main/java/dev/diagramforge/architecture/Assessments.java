package dev.diagramforge.architecture;

import dev.diagramforge.architecture.GraphStore.Scope;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * Read immutable snapshots through the normal active-owner predicates. No mutation or external I/O.
 */
@RestController
@Profile("platform")
@RequestMapping("/api/v1/projects/{project}/architectures/{architecture}")
class Assessments {
    private final GraphStore graphs;
    private final AuditCache auditor;
    private final FailureSimulator simulator;

    Assessments(GraphStore graphs, AuditCache auditor, FailureSimulator simulator) {
        this.graphs = graphs;
        this.auditor = auditor;
        this.simulator = simulator;
    }

    @ModelAttribute(binding = false)
    Scope scope(@PathVariable UUID project, @AuthenticationPrincipal Jwt user) {
        return new Scope(project, UUID.fromString(user.getSubject()));
    }

    record AuditRequest(@NotNull UUID versionId, @Valid HealthAuditor.Settings settings) {}

    record SimulationRequest(
            @NotNull UUID versionId,
            UUID compareVersionId,
            @NotNull @Valid FailureSimulator.Scenario scenario) {}

    @PostMapping("/audit")
    HealthAuditor.Report audit(
            @ModelAttribute Scope scope,
            @PathVariable UUID architecture,
            @Valid @RequestBody AuditRequest input) {
        var v = graphs.history(scope, architecture, input.versionId);
        return auditor.audit(
                scope,
                architecture,
                v,
                input.settings == null ? HealthAuditor.Settings.defaults() : input.settings);
    }

    @PostMapping("/simulate")
    FailureSimulator.Comparison simulate(
            @ModelAttribute Scope scope,
            @PathVariable UUID architecture,
            @Valid @RequestBody SimulationRequest input) {
        var version = graphs.history(scope, architecture, input.versionId);
        var other =
                input.compareVersionId == null
                        ? null
                        : graphs.history(scope, architecture, input.compareVersionId);
        return simulator.compare(input.scenario, version, other);
    }
}
