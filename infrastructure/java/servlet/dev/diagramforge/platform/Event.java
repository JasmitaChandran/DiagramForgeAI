package dev.diagramforge.platform;

import java.time.Instant;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** Wire envelope. Each service owns its payload interpretation and database records. */
public record Event(UUID eventId, Type eventType, int schemaVersion, String correlationId,
                    UUID projectId, Instant timestamp, JsonNode payload) {
    public enum Type {
        ArchitectureGenerationRequested, ArchitectureGenerationCompleted, ArchitectureGenerationFailed,
        ArchitectureVersionCreated, ArchitectureDecisionChanged, DocumentUploaded, DocumentIndexed, DocumentIndexingFailed,
        ArchitectureAnalysisRequested, ArchitectureAnalysisCompleted, ArchitectureAnalysisFailed
    }

    public Event {
        if (eventId == null || eventType == null || schemaVersion != 1 || projectId == null
                || timestamp == null || !Correlation.valid(correlationId) || payload == null || !payload.isObject()) {
            throw new IllegalArgumentException("Invalid event envelope");
        }
        String key = switch (eventType) {
            case DocumentUploaded, DocumentIndexed, DocumentIndexingFailed -> "documentId";
            case ArchitectureDecisionChanged -> "decisionId";
            case ArchitectureVersionCreated -> "versionId";
            default -> "jobId";
        };
        requiredId(payload, key);
    }

    public UUID id(String field) {
        return requiredId(payload, field);
    }

    private static UUID requiredId(JsonNode payload, String field) {
        var text = payload.path(field).asString("");
        var id = UUID.fromString(text);
        if (!id.toString().equals(text)) throw new IllegalArgumentException("Expected canonical UUID");
        return id;
    }
}
