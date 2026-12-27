package dev.diagramforge.architecture;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.*;

/** Compare typed snapshots as maps of stable elements. Lists within an element are atomic. */
@Component
class GraphHistory {
    private final ObjectMapper json;

    GraphHistory(ObjectMapper json) {
        this.json = json;
    }

    enum Category {
        STRUCTURAL,
        CONFIGURATION,
        TECHNOLOGY,
        COMMUNICATION,
        LAYOUT,
        DOCUMENTATION
    }

    enum Side {
        TARGET,
        SOURCE
    }

    record Change(String path, String type, Category category, JsonNode before, JsonNode after) {}

    record Diff(boolean layoutOnly, List<Change> changes) {}

    record Conflict(String path, JsonNode base, JsonNode target, JsonNode source) {}

    record Merge(
            String name, String description, ArchitectureGraph graph, List<Conflict> conflicts) {}

    private static final List<String> COLLECTIONS =
            List.of("nodes", "edges", "groups", "decisions", "proposals");

    private ObjectNode document(ArchitectureVersion v) {
        ObjectNode doc = json.valueToTree(v.graph());
        for (String kind : COLLECTIONS) {
            ObjectNode map = json.createObjectNode();
            for (var element : doc.path(kind)) map.set(element.path("id").asString(), element);
            doc.set(kind, map);
        }
        doc.put("name", v.name());
        doc.put("description", v.description());
        return doc;
    }

    private static Set<String> keys(JsonNode... nodes) {
        var keys = new TreeSet<String>();
        for (var node : nodes)
            if (node != null) node.properties().forEach(e -> keys.add(e.getKey()));
        return keys;
    }

    private static Category category(String path) {
        String[] parts = path.split("/");
        if (parts[1].equals("canvas")) return Category.LAYOUT;
        if (!Set.of("nodes", "edges", "groups").contains(parts[1])) return Category.DOCUMENTATION;
        if (parts.length == 3) return Category.STRUCTURAL;
        return switch (parts[3]) {
            case "position", "dimensions", "groupId" -> Category.LAYOUT;
            case "displayName", "name", "description", "responsibilities", "evidenceReferences" ->
                    Category.DOCUMENTATION;
            case "componentType", "sourceNodeId", "targetNodeId" -> Category.STRUCTURAL;
            case "technology" -> Category.TECHNOLOGY;
            case "protocol", "communicationType", "dependencyType" -> Category.COMMUNICATION;
            default -> Category.CONFIGURATION;
        };
    }

    Diff compare(ArchitectureVersion from, ArchitectureVersion to) {
        var changes = new ArrayList<Change>();
        difference("", document(from), document(to), changes);
        return new Diff(
                !changes.isEmpty() && changes.stream().allMatch(c -> c.category == Category.LAYOUT),
                changes);
    }

    private void difference(String path, JsonNode from, JsonNode to, List<Change> changes) {
        if (Objects.equals(from, to)) return;
        if (from != null && to != null && from.isObject() && to.isObject()) {
            for (String key : keys(from, to))
                difference(path + "/" + key, from.get(key), to.get(key), changes);
        } else
            changes.add(
                    new Change(
                            path,
                            from == null ? "ADDED" : to == null ? "REMOVED" : "MODIFIED",
                            category(path),
                            from,
                            to));
    }

    // If one side refers to something deleted by the other, both the reference and
    // referenced element need explicit choices. A one-sided edit can otherwise leave a dangling ID.
    private static void references(
            ObjectNode base, ObjectNode side, ObjectNode other, Set<String> manual) {
        for (String kind : COLLECTIONS)
            for (var entry : side.path(kind).properties()) {
                String id = entry.getKey();
                JsonNode item = entry.getValue(), old = base.path(kind).get(id);
                if (Objects.equals(old, item)) continue;
                var refs = new ArrayList<String>();
                if (kind.equals("edges")) {
                    refs.add("/nodes/" + item.path("sourceNodeId").asString());
                    refs.add("/nodes/" + item.path("targetNodeId").asString());
                    if (item.path("semantics").has("alternativeEdgeId"))
                        refs.add(
                                "/edges/"
                                        + item.path("semantics")
                                                .path("alternativeEdgeId")
                                                .asString());
                }
                if (kind.equals("nodes") && item.has("groupId"))
                    refs.add("/groups/" + item.path("groupId").asString());
                for (var n : item.path("nodeIds")) refs.add("/nodes/" + n.asString());
                for (String ref : refs)
                    if (!base.at(ref).isMissingNode() && other.at(ref).isMissingNode()) {
                        manual.add("/" + kind + "/" + id);
                        manual.add(ref);
                    }
            }
    }

    Merge merge(
            ArchitectureVersion base,
            ArchitectureVersion target,
            ArchitectureVersion source,
            Map<String, Side> choices) {
        var conflicts = new ArrayList<Conflict>();
        var original = document(base);
        var ours = document(target);
        var theirs = document(source);
        var manual = new HashSet<String>();
        references(original, ours, theirs, manual);
        references(original, theirs, ours, manual);
        ObjectNode doc =
                (ObjectNode) combine("", original, ours, theirs, manual, choices, conflicts);
        var paths = new HashSet<String>();
        for (var c : conflicts) paths.add(c.path());
        if (!paths.containsAll(choices.keySet())) throw GraphErrors.invalid("UNKNOWN_RESOLUTION");
        for (String kind : COLLECTIONS) {
            var array = json.createArrayNode();
            for (var entry : doc.path(kind).properties()) array.add(entry.getValue());
            doc.set(kind, array);
        }
        String name = doc.remove("name").asString();
        String description = doc.remove("description").asString();
        return new Merge(
                name,
                description,
                json.treeToValue(doc, ArchitectureGraph.class),
                List.copyOf(conflicts));
    }

    private JsonNode combine(
            String path,
            JsonNode base,
            JsonNode target,
            JsonNode source,
            Set<String> manual,
            Map<String, Side> choices,
            List<Conflict> conflicts) {
        if (Objects.equals(target, source)) return target;
        if (manual.contains(path)) {
            conflicts.add(new Conflict(path, base, target, source));
            return choices.get(path) == Side.SOURCE ? source : target;
        }
        // Always walk root and element maps so a one-sided deletion cannot hide a reference
        // conflict.
        if (!path.isEmpty() && !COLLECTIONS.contains(path.substring(1))) {
            if (Objects.equals(source, base)) return target;
            if (Objects.equals(target, base)) return source;
        }
        // Concurrent additions of the same ID and delete/edit races require a whole-element choice.
        if (target != null
                && target.isObject()
                && source != null
                && source.isObject()
                && (base != null && base.isObject()
                        || base == null && path.endsWith("/configuration"))) {
            var result = json.createObjectNode();
            for (String key : keys(target, source, base)) {
                var child =
                        combine(
                                path + "/" + key,
                                base == null ? null : base.get(key),
                                target.get(key),
                                source.get(key),
                                manual,
                                choices,
                                conflicts);
                if (child != null) result.set(key, child);
            }
            return result;
        }
        conflicts.add(new Conflict(path, base, target, source));
        return choices.get(path) == Side.SOURCE ? source : target;
    }

    record Parents(UUID id, UUID parentId, UUID mergeParentId) {}

    static UUID ancestor(List<Parents> lineage, UUID target, UUID source) {
        var parents = new HashMap<UUID, Parents>();
        for (var p : lineage) parents.put(p.id, p);
        var common = reachable(parents, target);
        common.retainAll(reachable(parents, source));
        // Common ancestors are closed upwards, so removing their direct parents leaves the best
        // bases.
        var best = new HashSet<>(common);
        for (var id : common) {
            var p = parents.get(id);
            best.remove(p.parentId);
            best.remove(p.mergeParentId);
        }
        if (best.size() != 1) throw GraphErrors.invalid("AMBIGUOUS_MERGE_BASE");
        return best.iterator().next();
    }

    private static Set<UUID> reachable(Map<UUID, Parents> parents, UUID head) {
        var queue = new ArrayDeque<UUID>();
        var seen = new HashSet<UUID>();
        queue.add(head);
        while (!queue.isEmpty()) {
            var id = queue.remove();
            if (!seen.add(id)) continue;
            var p = parents.get(id);
            if (p == null) throw GraphErrors.invalid("MISSING_PARENT");
            if (p.parentId != null) queue.add(p.parentId);
            if (p.mergeParentId != null) queue.add(p.mergeParentId);
        }
        return seen;
    }
}
