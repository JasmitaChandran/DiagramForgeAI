package dev.diagramforge.architecture;

import dev.diagramforge.architecture.GraphStore.Scope;

import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.UUID;

@Component
@Profile("platform")
class AuditCache {
    private final HealthAuditor auditor;
    private final StringRedisTemplate cache;
    private final ObjectMapper json;
    private final MeterRegistry metrics;
    private final boolean enabled;

    AuditCache(
            HealthAuditor auditor,
            StringRedisTemplate cache,
            ObjectMapper json,
            MeterRegistry metrics,
            @Value("${AUDIT_CACHE_ENABLED:false}") boolean enabled) {
        this.auditor = auditor;
        this.cache = cache;
        this.json = json;
        this.metrics = metrics;
        this.enabled = enabled;
    }

    // The controller loads the authorized, active snapshot even on hits. Custom rubrics bypass
    // caching.
    HealthAuditor.Report audit(
            Scope scope,
            UUID architecture,
            ArchitectureVersion version,
            HealthAuditor.Settings settings) {
        if (!enabled || !HealthAuditor.Settings.defaults().equals(settings))
            return auditor.audit(version.id(), version.graph(), settings);
        String key =
                "df:audit:v1:"
                        + scope.owner()
                        + ":"
                        + scope.project()
                        + ":"
                        + architecture
                        + ":"
                        + version.id();
        boolean writable = true;
        try {
            String value = cache.opsForValue().get(key);
            if (value != null) {
                var report = json.readValue(value, HealthAuditor.Report.class);
                if (report != null
                        && version.id().equals(report.versionId())
                        && settings.equals(report.settings())
                        && auditor.catalog()
                                .equals(
                                        report.results().stream()
                                                .map(HealthAuditor.Result::rule)
                                                .toList())) {
                    count("hit");
                    return report;
                }
            }
            count("miss");
        } catch (RuntimeException unavailable) {
            count("read_error");
            writable = false;
        }
        var result = auditor.audit(version.id(), version.graph(), settings);
        if (writable) {
            try {
                cache.opsForValue()
                        .set(key, json.writeValueAsString(result), Duration.ofMinutes(5));
            } catch (RuntimeException unavailable) {
                count("write_error");
            }
        }
        return result;
    }

    private void count(String outcome) {
        metrics.counter("diagramforge.audit.cache", "outcome", outcome).increment();
    }
}
