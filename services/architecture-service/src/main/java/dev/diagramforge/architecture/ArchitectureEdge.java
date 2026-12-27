package dev.diagramforge.architecture;

import com.fasterxml.jackson.annotation.JsonInclude;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
record ArchitectureEdge(
        @NotNull UUID id,
        @NotNull UUID sourceNodeId,
        @NotNull UUID targetNodeId,
        @NotBlank @Size(max = 64) String protocol,
        @NotNull CommunicationType communicationType,
        @NotNull DependencyType dependencyType,
        @Size(max = 2000) String description,
        @Min(1) @Max(3600000) Integer timeoutMs,
        @Valid RetryPolicy retryPolicy,
        @NotNull FailureBehavior failureBehavior,
        @NotNull Criticality criticality,
        @Valid CircuitBreaker circuitBreaker,
        @Pattern(regexp = "[A-Za-z0-9_.-]{1,100}") String deadLetterQueue,
        @Valid Semantics semantics)
        implements ArchitectureGraph.Element {

    ArchitectureEdge(
            UUID id,
            UUID sourceNodeId,
            UUID targetNodeId,
            String protocol,
            CommunicationType communicationType,
            DependencyType dependencyType,
            String description,
            Integer timeoutMs,
            RetryPolicy retryPolicy,
            FailureBehavior failureBehavior,
            Criticality criticality) {
        this(
                id,
                sourceNodeId,
                targetNodeId,
                protocol,
                communicationType,
                dependencyType,
                description,
                timeoutMs,
                retryPolicy,
                failureBehavior,
                criticality,
                null,
                null,
                null);
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Semantics(
            Boolean idempotent,
            Boolean encrypted,
            Boolean timeoutDisabled,
            Boolean transactionalOutbox,
            Boolean cachedData,
            @Min(0) @Max(3600000) Integer latencyMs,
            UUID alternativeEdgeId,
            @Size(max = 120) String workflow) {}

    Semantics facts() {
        return semantics == null ? EMPTY : semantics;
    }

    private static final Semantics EMPTY =
            new Semantics(null, null, null, null, null, null, null, null);

    record CircuitBreaker(
            @NotNull @Min(1) @Max(100) Integer failureRatePercent,
            @NotNull @Min(100) @Max(3600000) Integer openIntervalMs) {}

    enum CommunicationType {
        SYNCHRONOUS,
        ASYNCHRONOUS,
        EVENT_DRIVEN,
        DATABASE_ACCESS,
        CACHE_ACCESS
    }

    enum DependencyType {
        REQUIRED,
        OPTIONAL
    }

    enum FailureBehavior {
        FAIL_FAST,
        FALLBACK,
        DEGRADE,
        DEAD_LETTER
    }

    enum Criticality {
        LOW,
        MEDIUM,
        HIGH,
        CRITICAL
    }

    record RetryPolicy(
            @NotNull @Min(1) @Max(10) Integer maxAttempts,
            @NotNull @Min(0) @Max(60000) Integer backoffMs) {}
}
