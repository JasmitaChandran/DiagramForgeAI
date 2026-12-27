package dev.diagramforge.ai;

import static dev.diagramforge.ai.DraftIssue.Code.*;

import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;

import org.springframework.core.io.ClassPathResource;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.*;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Ollama constrains decoding. This separate validation is the trust boundary. */
final class PromptSchema<T> {
    static final String VERSION = "v1";
    static final JsonMapper JSON =
            JsonMapper.builder()
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .build();
    final String name;
    final String version;
    final String system;
    final Schema schema;
    private final Class<T> type;

    PromptSchema(String name, Class<T> type) {
        this(name, type, VERSION);
    }

    PromptSchema(String name, Class<T> type, String version) {
        this.version = version;
        this.name = name;
        this.type = type;
        this.schema =
                SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
                        .getSchema(JSON.readTree(resource(name + ".schema.json")));
        system = resource("system.txt") + resource(name + ".txt");
    }

    JsonNode format(Object payload) {
        var copy = schema.getSchemaNode().deepCopy();
        var fields = copy.path("properties");
        if (payload instanceof Proposal.Brief brief) {
            var component = fields.path("nodes").path("items").path("properties");
            var source = (tools.jackson.databind.node.ObjectNode) component.path("source");
            var keys = source.putArray("enum").add("");
            brief.documentExcerpts().forEach(s -> keys.add(s.key()));
            if (version.equals("v2")) {
                var decision =
                        (tools.jackson.databind.node.ObjectNode)
                                fields.path("decisions").path("items");
                decision.withArray("required").add("source");
                ((tools.jackson.databind.node.ObjectNode)
                                decision.path("properties").path("source"))
                        .set("enum", keys.deepCopy());
            }
            if (brief.style() != Proposal.Style.AUTO)
                ((tools.jackson.databind.node.ObjectNode) fields.path("style"))
                        .putArray("enum")
                        .add(brief.style().name());
        } else if (payload instanceof ChangePlanning.Brief change) {
            var choices =
                    ((tools.jackson.databind.node.ObjectNode) fields.path("choice"))
                            .putArray("enum")
                            .add("C0");
            change.options().keySet().forEach(key -> choices.add(key));
            var sources =
                    ((tools.jackson.databind.node.ObjectNode) fields.path("source"))
                            .putArray("enum")
                            .add("");
            change.evidence().forEach(s -> sources.add(s.key()));
        } else if (payload instanceof Proposal.Modification change) {
            var keys =
                    ((tools.jackson.databind.node.ObjectNode) fields.path("source"))
                            .putArray("enum");
            change.documentExcerpts().forEach(s -> keys.add(s.key()));
        } else if (payload instanceof java.util.List<?> clauses) {
            ((tools.jackson.databind.node.ObjectNode) fields.path("labels"))
                    .put("minItems", clauses.size())
                    .put("maxItems", clauses.size());
        }
        return copy;
    }

    String resource(String name) {
        return resource(version, name);
    }

    static String resource(String version, String name) {
        try {
            return new ClassPathResource("prompts/" + version + "/" + name)
                    .getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException missing) {
            throw new IllegalStateException("Missing prompt resource", missing);
        }
    }

    T parse(String raw) {
        var tree = read(raw);
        var errors = schema.validate(tree);
        if (!errors.isEmpty()) throw schemaError(errors.iterator().next());
        checkStrings(tree, "$");
        try {
            return JSON.treeToValue(tree, type);
        } catch (tools.jackson.core.JacksonException malformed) {
            throw new Invalid(SCHEMA_MISMATCH, "$", "Use the required field types.");
        }
    }

    static JsonNode read(String raw) {
        if (raw == null || raw.isBlank())
            throw new Invalid(
                    EMPTY_RESPONSE, "$", "The model returned no JSON. Return a complete object.");
        if (raw.length() > 32000)
            throw new Invalid(
                    OUTPUT_LIMIT,
                    "$",
                    "The response exceeded 32,000 characters. Shorten the design.");
        try {
            return JSON.readTree(raw);
        } catch (tools.jackson.core.JacksonException malformed) {
            throw new Invalid(
                    MALFORMED_JSON,
                    "$",
                    "The model must return one complete JSON object with unique keys.");
        }
    }

    private Invalid schemaError(com.networknt.schema.Error error) {
        // Never expose validator messages, unknown keys or rejected values.
        JsonNode rule = schema.getSchemaNode();
        var location = error.getInstanceLocation();
        String path = "$";
        for (int i = 0; i < location.getNameCount(); i++) {
            Object part = location.getElement(i);
            if (part instanceof Integer index && rule.has("items")) {
                path += "[" + index + "]";
                rule = rule.path("items");
            } else if (part instanceof String field && rule.path("properties").has(field)) {
                path += "." + field;
                rule = rule.path("properties").path(field);
            } else break;
        }
        String keyword = error.getKeyword();
        String message =
                switch (keyword) {
                    case "required" -> "A required field is missing.";
                    case "additionalProperties" -> "Remove fields outside the response schema.";
                    case "enum" -> "Use a supported value from the schema.";
                    case "type" -> "Use the field type specified by the schema.";
                    case "maxItems" -> "Use at most " + rule.path(keyword).asInt() + " entries.";
                    case "minItems" ->
                            "Include at least " + rule.path(keyword).asInt() + " entries.";
                    case "maxLength" ->
                            "Use at most " + rule.path(keyword).asInt() + " characters.";
                    case "minLength" -> "Provide a nonempty value.";
                    default -> "Follow the response schema for this field.";
                };
        if ("required".equals(keyword)
                && error.getProperty() != null
                && rule.path("properties").has(error.getProperty()))
            path += "." + error.getProperty();
        return new Invalid(SCHEMA_MISMATCH, path, message);
    }

    private static void checkStrings(JsonNode node, String path) {
        if (node.isString()) {
            String s = node.asString();
            if ((!s.isEmpty() && s.isBlank())
                    || s.codePoints()
                            .anyMatch(
                                    c ->
                                            Character.isISOControl(c)
                                                    || Character.getType(c) == Character.SURROGATE
                                                    || c == 0x202e))
                throw new Invalid(UNSAFE_TEXT, path, "Use plain text on one line per field.");
        } else if (node.isObject()) {
            // All prompt objects disallow extra properties and have already passed the schema.
            for (var entry : node.properties())
                checkStrings(entry.getValue(), path + "." + entry.getKey());
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) checkStrings(node.get(i), path + "[" + i + "]");
        }
    }

    static final class Invalid extends IllegalArgumentException {
        final DraftIssue.Code code;
        final String path;

        Invalid(String message) {
            this(POLICY, "$", message);
        }

        Invalid(DraftIssue.Code code, String path, String message) {
            super(message);
            this.code = code;
            this.path = path;
        }
    }
}
