package dev.diagramforge.architecture;

import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** A null path ID means append. A null replacement means delete. */
final class GraphEdits {
    private GraphEdits() {}

    static ArchitectureGraph node(ArchitectureGraph graph, UUID id, ArchitectureNode node) {
        var result = graph.withNodes(edit(graph.nodes(), id, node));
        if (node != null) return result;
        return result.withEdges(graph.edges().stream()
                .filter(e -> !id.equals(e.sourceNodeId()) && !id.equals(e.targetNodeId())).toList());
    }

    static <T extends ArchitectureGraph.Element> List<T> edit(List<T> items, UUID id, T value) {
        var result = new ArrayList<>(items);
        if (id == null) {
            result.add(Objects.requireNonNull(value));
            return result;
        }
        if (value != null && !id.equals(value.id())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id().equals(id)) {
                if (value == null) result.remove(i);
                else result.set(i, value);
                return result;
            }
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
}
