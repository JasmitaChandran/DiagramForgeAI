package dev.diagramforge.ai;

import static dev.diagramforge.ai.PromptSchema.JSON;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.*;

/** Keep every valid link and all component metadata. Only the broken endpoints are editable. */
record EndpointRepair(ObjectNode original, List<Integer> indices, JsonNode format, String data) {
    static EndpointRepair plan(Proposal.Design design, String raw) {
        var keys = new LinkedHashSet<String>();
        var components = new ArrayList<Map<String, String>>();
        for (var node : design.nodes()) {
            keys.add(node.key());
            components.add(Map.of("key", node.key(), "name", node.name(), "type", node.type()));
        }
        if (keys.size() < 2) return null;
        var indices = new ArrayList<Integer>();
        var broken = new ArrayList<Proposal.Link>();
        for (int i = 0; i < design.edges().size(); i++) {
            var edge = design.edges().get(i);
            if (!keys.contains(edge.from())
                    || !keys.contains(edge.to())
                    || edge.from().equals(edge.to())) {
                indices.add(i);
                broken.add(edge);
            }
        }
        if (indices.isEmpty()) return null;
        var key = Map.of("type", "string", "enum", keys);
        var pair =
                Map.of(
                        "type",
                        "object",
                        "properties",
                        Map.of("from", key, "to", key),
                        "required",
                        List.of("from", "to"),
                        "additionalProperties",
                        false);
        var pairs =
                Map.of(
                        "type",
                        "array",
                        "items",
                        pair,
                        "minItems",
                        broken.size(),
                        "maxItems",
                        broken.size());
        var schema =
                JSON.valueToTree(
                        Map.of(
                                "type",
                                "object",
                                "properties",
                                Map.of("links", pairs),
                                "required",
                                List.of("links"),
                                "additionalProperties",
                                false));
        return new EndpointRepair(
                (ObjectNode) JSON.readTree(raw),
                indices,
                schema,
                JSON.writeValueAsString(Map.of("components", components, "brokenLinks", broken)));
    }

    String apply(String raw) {
        var patch = PromptSchema.read(raw);
        var links = patch.path("links");
        if (!patch.isObject()
                || patch.size() != 1
                || !links.isArray()
                || links.size() != indices.size())
            throw new PromptSchema.Invalid(
                    DraftIssue.Code.SCHEMA_MISMATCH,
                    "$.links",
                    "The repair must supply one pair of endpoints for each broken connection.");
        var edges = original.path("edges");
        for (int i = 0; i < indices.size(); i++) {
            var pair = links.get(i);
            var index = indices.get(i);
            if (!pair.isObject()
                    || pair.size() != 2
                    || !pair.path("from").isString()
                    || !pair.path("to").isString())
                throw new PromptSchema.Invalid(
                        DraftIssue.Code.SCHEMA_MISMATCH,
                        "$.edges[" + index + "]",
                        "The repair must contain only source and target component keys.");
            var edge = (ObjectNode) edges.get(index);
            edge.set("from", pair.get("from"));
            edge.set("to", pair.get("to"));
        }
        // The caller reparses the whole candidate and checks every key, citation and graph rule.
        return JSON.writeValueAsString(original);
    }
}
