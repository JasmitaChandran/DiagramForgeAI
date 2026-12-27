package dev.diagramforge.architecture;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

record Architecture(
        UUID id,
        UUID projectId,
        ArchitectureBranch branch,
        ArchitectureVersion version,
        List<ArchitectureIssue> issues) {}

record ArchitectureBranch(String name, long revision, UUID headId) {}

record ArchitectureVersion(
        UUID id,
        UUID parentId,
        UUID authorId,
        Instant createdAt,
        String name,
        String description,
        ArchitectureGraph graph,
        String branchName,
        String label,
        String notes,
        String message,
        UUID mergeParentId,
        UUID restoredFromId) {
    ArchitectureVersion(
            UUID id,
            UUID parentId,
            UUID authorId,
            Instant createdAt,
            String name,
            String description,
            ArchitectureGraph graph) {
        this(
                id,
                parentId,
                authorId,
                createdAt,
                name,
                description,
                graph,
                "main",
                "",
                "",
                "Save architecture",
                null,
                null);
    }
}

record ArchitectureIssue(Severity severity, String code, List<UUID> elementIds) {
    enum Severity {
        WARNING,
        ERROR
    }
}
