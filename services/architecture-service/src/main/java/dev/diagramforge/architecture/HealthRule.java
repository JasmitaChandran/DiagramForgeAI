package dev.diagramforge.architecture;

import java.util.*;
import java.util.function.Function;

interface HealthRule {
    enum Category {
        RELIABILITY,
        SECURITY,
        SCALABILITY,
        MAINTAINABILITY,
        COUPLING,
        OBSERVABILITY
    }

    enum Severity {
        HIGH,
        MEDIUM,
        LOW
    }

    enum Style {
        UNSPECIFIED,
        MICROSERVICES,
        MONOLITH,
        MODULAR_MONOLITH,
        EVENT_DRIVEN,
        LAYERED,
        HEXAGONAL,
        SERVERLESS
    }

    enum Status {
        PASS,
        REVIEW,
        UNKNOWN,
        NOT_APPLICABLE,
        DISABLED
    }

    record Definition(
            String id,
            String name,
            String description,
            Severity severity,
            Category category,
            List<Style> styles,
            String version,
            int defaultWeight,
            String recommendation) {}

    record Check(Status status, List<UUID> nodes, List<UUID> edges, String explanation) {}

    record Context(DependencyGraph graph, HealthAuditor.Settings settings) {}

    Definition definition();

    List<Check> assess(Context context);

    record Strategy(Definition definition, Function<Context, List<Check>> logic)
            implements HealthRule {
        public List<Check> assess(Context context) {
            return logic.apply(context);
        }
    }
}
