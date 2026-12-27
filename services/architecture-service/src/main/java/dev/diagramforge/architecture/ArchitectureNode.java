package dev.diagramforge.architecture;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
record ArchitectureNode(
        @NotNull UUID id,
        @NotBlank @Size(max = 120) String displayName,
        @NotNull ComponentType componentType,
        @Size(max = 120) String technology,
        @Size(max = 2000) String description,
        @NotNull @Valid Position position,
        @NotNull @Valid Dimensions dimensions,
        @Size(max = 24) List<@NotBlank @Size(max = 256) String> responsibilities,
        @Valid Deployment deployment,
        @Size(max = 32) Map<@Pattern(regexp = "[A-Za-z][A-Za-z0-9_.-]{0,63}") String,
                            @NotNull @Size(max = 512) String> configuration,
        @Size(max = 16) List<@NotNull @Valid EvidenceReference> evidenceReferences,
        @Valid Availability availability,
        UUID groupId) implements ArchitectureGraph.Element {

    ArchitectureNode {
        if (responsibilities != null) responsibilities = ArchitectureGraph.frozen(responsibilities);
        if (configuration != null) configuration = Collections.unmodifiableMap(new LinkedHashMap<>(configuration));
        if (evidenceReferences != null) evidenceReferences = ArchitectureGraph.frozen(evidenceReferences);
    }

    enum ComponentType {
        CLIENT, API_GATEWAY, MICROSERVICE, DATABASE, CACHE, MESSAGE_BROKER, LOAD_BALANCER,
        AUTH_SERVICE, EXTERNAL_API, OBJECT_STORAGE, WORKER, CONTAINER, MONITORING, CUSTOM
    }

    record Position(@NotNull @Min(-1000000) @Max(1000000) Double x,
                    @NotNull @Min(-1000000) @Max(1000000) Double y) {}
    record Dimensions(@NotNull @Min(1) @Max(10000) Double width,
                      @NotNull @Min(1) @Max(10000) Double height) {}
    record Deployment(@NotBlank @Size(max = 120) String environment,
                      @NotBlank @Size(max = 120) String region,
                      @NotNull @Min(1) @Max(1000) Integer replicas) {}
    enum Redundancy { NONE, ACTIVE_ACTIVE, ACTIVE_PASSIVE }
    record Availability(@NotNull @DecimalMin("0") @DecimalMax("100") Double targetPercent,
                        @NotNull Redundancy redundancy) {}
}

record EvidenceReference(@NotNull UUID id, @NotNull UUID documentId,
                         @NotBlank @Size(max = 120) String documentRevision,
                         @NotBlank @Size(max = 256) String chunkId) implements ArchitectureGraph.Element {}
