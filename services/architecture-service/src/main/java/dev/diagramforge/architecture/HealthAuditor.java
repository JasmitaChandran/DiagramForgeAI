package dev.diagramforge.architecture;

import static dev.diagramforge.architecture.HealthRule.*;
import static dev.diagramforge.architecture.HealthRule.Status.*;

import jakarta.validation.constraints.*;

import org.springframework.stereotype.Component;

import java.util.*;

@Component
class HealthAuditor {
    record Settings(
            Style style,
            @Min(1) @Max(99) Integer maxFanOut,
            @Min(2) @Max(99) Integer chainLength,
            @Min(2) @Max(100) Integer fragmentCount,
            @Size(max = 64) Map<@NotBlank String, @NotNull @Min(0) @Max(10) Integer> weights) {
        Settings {
            if (style == null) style = Style.UNSPECIFIED;
            if (maxFanOut == null) maxFanOut = 5;
            if (chainLength == null) chainLength = 3;
            if (fragmentCount == null) fragmentCount = 4;
            weights =
                    weights == null
                            ? Map.of()
                            : Collections.unmodifiableMap(new LinkedHashMap<>(weights));
        }

        static Settings defaults() {
            return new Settings(null, null, null, null, null);
        }
    }

    record Result(
            Definition rule,
            int weight,
            Status status,
            int passed,
            int reviews,
            int unknown,
            List<Check> findings) {}

    record Score(
            Integer score,
            int coverage,
            int applicableRules,
            int assessedChecks,
            int unknownChecks) {}

    record Report(
            UUID versionId,
            Settings settings,
            Score overall,
            Map<Category, Score> categories,
            List<Result> results,
            String formula) {}

    static final String FORMULA =
            "For each applicable rule, divide its weight equally among its checks. Score = 100 ×"
                + " passing weight / assessed weight. Coverage = 100 × assessed weight / applicable"
                + " weight. Unknown checks only count toward applicable weight. Disabled and"
                + " inapplicable rules are excluded. No assessed weight means no score. Round once"
                + " to whole percentages.";

    private final List<HealthRule> rules;
    private final Set<String> ids = new HashSet<>();

    HealthAuditor(List<HealthRule> extensions) {
        var all = new ArrayList<>(HealthRules.catalog());
        all.addAll(extensions);
        for (var rule : all)
            if (!ids.add(rule.definition().id()))
                throw new IllegalArgumentException("Duplicate health rule");
        rules = List.copyOf(all);
    }

    List<Definition> catalog() {
        return rules.stream().map(HealthRule::definition).toList();
    }

    Report audit(UUID versionId, ArchitectureGraph graph, Settings settings) {
        if (!ids.containsAll(settings.weights.keySet())) throw GraphErrors.invalid("UNKNOWN_RULE");
        var context = new Context(new DependencyGraph(graph), settings);
        var results = new ArrayList<Result>();
        for (var strategy : rules) {
            var rule = strategy.definition();
            int weight = settings.weights.getOrDefault(rule.id(), rule.defaultWeight());
            List<Check> checks =
                    weight > 0 && rule.styles().contains(settings.style())
                            ? strategy.assess(context)
                            : List.of();
            var findings = checks.stream().filter(c -> c.status() != PASS).toList();
            int reviews = (int) findings.stream().filter(c -> c.status() == REVIEW).count();
            int unknown = findings.size() - reviews;
            Status status =
                    weight == 0
                            ? DISABLED
                            : checks.isEmpty()
                                    ? NOT_APPLICABLE
                                    : reviews > 0 ? REVIEW : unknown > 0 ? UNKNOWN : PASS;
            results.add(
                    new Result(
                            rule,
                            weight,
                            status,
                            checks.size() - findings.size(),
                            reviews,
                            unknown,
                            findings));
        }
        var categories = new EnumMap<Category, Score>(Category.class);
        for (var category : Category.values())
            categories.put(
                    category,
                    score(results.stream().filter(r -> r.rule.category() == category).toList()));
        return new Report(versionId, settings, score(results), categories, results, FORMULA);
    }

    private Score score(List<Result> rules) {
        double total = 0, assessed = 0, passed = 0;
        int count = 0, known = 0, unknown = 0;
        for (var r : rules) {
            int checked = r.passed + r.reviews;
            int size = checked + r.unknown;
            if (size == 0) continue;
            count++;
            total += r.weight;
            assessed += r.weight * (double) checked / size;
            passed += r.weight * (double) r.passed / size;
            known += checked;
            unknown += r.unknown;
        }
        return new Score(
                assessed == 0 ? null : (int) Math.round(100 * passed / assessed),
                total == 0 ? 0 : (int) Math.round(100 * assessed / total),
                count,
                known,
                unknown);
    }
}
