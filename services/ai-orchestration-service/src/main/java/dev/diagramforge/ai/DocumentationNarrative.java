package dev.diagramforge.ai;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.JsonNode;

import java.util.UUID;

/** The model selects which verified observation to explain. It cannot supply publishable claims. */
final class DocumentationNarrative {
    enum Focus {
        DEPENDENCIES,
        RESPONSIBILITIES,
        DEPLOYMENT
    }

    record Choice(Focus focus) {}

    record Facts(int incoming, int outgoing, int responsibilities, Integer replicas) {}

    static Facts resolve(JsonNode graph, UUID id) {
        String key = id.toString();
        for (var node : graph.path("nodes")) {
            if (!key.equals(node.path("id").asString(""))) continue;
            int incoming = 0;
            int outgoing = 0;
            for (var edge : graph.path("edges")) {
                if (key.equals(edge.path("targetNodeId").asString(""))) incoming++;
                if (key.equals(edge.path("sourceNodeId").asString(""))) outgoing++;
            }
            var replicas = node.path("deployment").path("replicas");
            return new Facts(
                    incoming,
                    outgoing,
                    node.path("responsibilities").size(),
                    replicas.isIntegralNumber() ? replicas.asInt() : null);
        }
        throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT);
    }

    static FindingExplanation.Text write(Facts facts, Choice choice) {
        return switch (choice.focus()) {
            case DEPENDENCIES ->
                    new FindingExplanation.Text(
                            "The selected component has "
                                    + facts.incoming()
                                    + " incoming and "
                                    + facts.outgoing()
                                    + " outgoing connections in this design.",
                            "Review dependency criticality and document the expected behavior if an"
                                + " outgoing connection fails.");
            case RESPONSIBILITIES ->
                    new FindingExplanation.Text(
                            "The selected component lists "
                                    + facts.responsibilities()
                                    + " responsibilities in this version.",
                            "Review the component boundary with its owners and record any"
                                + " responsibilities that are missing.");
            case DEPLOYMENT ->
                    new FindingExplanation.Text(
                            facts.replicas() == null
                                    ? "The selected component has no declared replica count in this"
                                          + " version."
                                    : "The selected component declares "
                                            + facts.replicas()
                                            + " replicas in this design.",
                            "Confirm capacity and failover assumptions with measurements before"
                                + " setting deployment targets.");
        };
    }
}
