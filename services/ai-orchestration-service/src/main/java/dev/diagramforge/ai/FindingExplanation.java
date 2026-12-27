package dev.diagramforge.ai;

import jakarta.validation.constraints.*;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.JsonNode;

import java.util.*;

// Resolve a single authoritative observation. Free text, graph metadata and client verdicts are
// never prompt inputs.
final class FindingExplanation {
    enum Kind {
        AUDIT,
        SIMULATION
    }

    record Request(
            @NotNull UUID architectureId,
            @NotNull UUID versionId,
            @NotNull Kind kind,
            @Pattern(regexp = "[A-Z_]{1,64}") String ruleId,
            @Min(0) @Max(299) Integer index,
            UUID elementId,
            JsonNode settings,
            JsonNode scenario) {
        Map<String, Object> body() {
            var body = new LinkedHashMap<String, Object>();
            body.put("versionId", versionId);
            if (kind == Kind.AUDIT) {
                if (ruleId == null || index == null || elementId != null || scenario != null)
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                if (settings != null) body.put("settings", settings);
            } else {
                if (scenario == null
                        || elementId == null
                        || index != null
                        || settings != null
                        || ruleId != null)
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                body.put("scenario", scenario);
            }
            return body;
        }
    }

    record Finding(String subject, String status, String reason, String recommendation) {}

    record Source(
            UUID versionId,
            UUID node,
            Finding finding,
            @com.fasterxml.jackson.annotation.JsonInclude(
                            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    DocumentationNarrative.Facts documentation) {
        Source(UUID versionId, UUID node, Finding finding) {
            this(versionId, node, finding, null);
        }
    }

    record Text(String explanation, String improvement) {
        Text check() {
            if (!explanation.matches("(?is).*\\b(may|might|could)\\b.*")
                    || explanation.matches(
                            "(?is).*\\b(will|guarantees?|always|inevitably|cannot|are lost|is"
                                    + " lost|no way)\\b.*"))
                throw new PromptSchema.Invalid(
                        "Describe a possible consequence with may, might or could. Avoid"
                                + " categorical claims.");
            return this;
        }
    }

    record Result(
            Source source,
            Text advice,
            String model,
            String promptVersion,
            List<Proposal.Call> calls) {}

    static Source resolve(Request request, JsonNode report) {
        if (request.kind() == Kind.AUDIT
                && report.path("versionId").asString("").equals(request.versionId().toString())) {
            for (var row : report.path("results")) {
                var rule = row.path("rule");
                if (!rule.path("id").asString("").equals(request.ruleId())) continue;
                var finding = row.path("findings").path(request.index());
                if (finding.isObject())
                    return new Source(
                            request.versionId(),
                            UUID.fromString(finding.path("nodes").path(0).asString()),
                            new Finding(
                                    rule.path("name").asString(),
                                    finding.path("status").asString(),
                                    finding.path("explanation").asString(),
                                    rule.path("recommendation").asString()));
            }
        } else if (request.kind() == Kind.SIMULATION) {
            var run = report.path("runs").path(0);
            for (String type : List.of("edges", "nodes"))
                for (var effect : run.path(type)) {
                    if (!effect.path("id").asString("").equals(request.elementId().toString())
                            || effect.path("state").asString("").equals("OPERATIONAL")
                            || !run.path("versionId")
                                    .asString("")
                                    .equals(request.versionId().toString())) continue;
                    var node =
                            effect.has("affectedNodeId")
                                    ? effect.path("affectedNodeId")
                                    : effect.path("id");
                    return new Source(
                            request.versionId(),
                            UUID.fromString(node.asString()),
                            new Finding(
                                    report.path("scenario").path("kind").asString(),
                                    effect.path("impact").asString(effect.path("state").asString()),
                                    effect.path("explanation").asString(),
                                    effect.path("recommendation").asString()));
                }
        }
        throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT);
    }
}
