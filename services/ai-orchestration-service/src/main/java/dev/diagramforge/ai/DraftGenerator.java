package dev.diagramforge.ai;

import static dev.diagramforge.ai.PromptSchema.JSON;

import dev.diagramforge.ai.Proposal.*;

import io.micrometer.core.instrument.MeterRegistry;

import jakarta.annotation.PreDestroy;

import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.Function;

@Component
class DraftGenerator {
    private final PromptSchema<Classification> extract =
            new PromptSchema<>("requirements", Classification.class);
    private final PromptSchema<Design> generate = new PromptSchema<>("generation", Design.class);
    private final PromptSchema<Design> grounded =
            new PromptSchema<>("generation", Design.class, "v2");
    private final PromptSchema<Advice> modification =
            new PromptSchema<>("modification", Advice.class, "v2");
    private final PromptSchema<DocumentationNarrative.Choice> documentation =
            new PromptSchema<>("documentation", DocumentationNarrative.Choice.class, "v6");
    private final PromptSchema<FindingExplanation.Text> explanation =
            new PromptSchema<>("explanation", FindingExplanation.Text.class, "v4");
    private final PromptSchema<DecisionDraft.Text> decision =
            new PromptSchema<>("decision", DecisionDraft.Text.class, "v5");
    private final PromptSchema<ChangePlanning.Selection> memoryPatch =
            new PromptSchema<>("patch", ChangePlanning.Selection.class, "v5");
    private final PromptSchema<ChangePlanning.Selection> patch =
            new PromptSchema<>("patch", ChangePlanning.Selection.class, "v3");
    private final boolean enabled;
    private final ChatModel model;
    private final LocalModels local;
    private final MeterRegistry metrics;
    private final int window;
    private final int timeout;
    private final Integer threads;
    private final ExecutorService inference =
            new ThreadPoolExecutor(
                    1,
                    1,
                    0,
                    TimeUnit.SECONDS,
                    new ArrayBlockingQueue<>(1),
                    new ThreadPoolExecutor.AbortPolicy());

    DraftGenerator(
            @Value("${GENERATION_ENABLED:false}") boolean enabled,
            ChatModel model,
            LocalModels local,
            MeterRegistry metrics,
            @Value("${GENERATION_CONTEXT:8192}") int window,
            @Value("${GENERATION_TIMEOUT_SECONDS:90}") int timeout,
            @Value("${OLLAMA_THREADS:0}") int threads) {
        if (threads < 0 || threads > 128)
            throw new IllegalArgumentException("Invalid Ollama thread count");
        this.threads = threads == 0 ? null : threads;
        if (window < 4096 || window > 32768 || timeout < 1 || timeout > 120)
            throw new IllegalArgumentException("Invalid generation limits");
        this.enabled = enabled;
        this.model = model;
        this.local = local;
        this.metrics = metrics;
        this.window = window;
        this.timeout = timeout;
    }

    record Draft(
            Proposal result,
            String failure,
            Review review,
            ChangePlanning.Plan plan,
            FindingExplanation.Result explanation,
            DecisionDraft.Result decision,
            List<DraftIssue> diagnostics) {
        Draft(
                Proposal result,
                String failure,
                Review review,
                ChangePlanning.Plan plan,
                FindingExplanation.Result explanation,
                DecisionDraft.Result decision) {
            this(result, failure, review, plan, explanation, decision, List.of());
        }

        Draft(
                Proposal result,
                String failure,
                Review review,
                ChangePlanning.Plan plan,
                FindingExplanation.Result explanation) {
            this(result, failure, review, plan, explanation, null);
        }

        Draft(Proposal result, String failure, Review review, ChangePlanning.Plan plan) {
            this(result, failure, review, plan, null);
        }

        Draft(Proposal result, String failure, Review review) {
            this(result, failure, review, null);
        }

        Draft(Proposal result, String failure) {
            this(result, failure, null);
        }
    }

    Draft generate(Input input, Consumer<String> progress) {
        if (!enabled) return new Draft(null, "MODEL_DISABLED");
        var calls = new ArrayList<Call>();
        try {
            progress.accept("SELECTING_MODEL");
            String tag = local.select();
            if (input.context().decision() != null) {
                var t = input.context().decision();
                var text =
                        run(
                                decision,
                                Map.of(
                                        "question",
                                        input.prompt(),
                                        "component",
                                        t.name(),
                                        "type",
                                        t.type(),
                                        "technology",
                                        t.technology()),
                                DecisionDraft.Text::check,
                                tag,
                                calls,
                                progress);
                return new Draft(
                        null,
                        null,
                        null,
                        null,
                        null,
                        new DecisionDraft.Result(
                                t, text, tag, decision.version, List.copyOf(calls)));
            }
            if (input.context().assessment() != null) {
                var source = input.context().assessment();
                if (source.documentation() != null) {
                    var facts = source.documentation();
                    var prose =
                            run(
                                    documentation,
                                    facts,
                                    choice -> DocumentationNarrative.write(facts, choice),
                                    tag,
                                    calls,
                                    progress);
                    return new Draft(
                            null,
                            null,
                            null,
                            null,
                            new FindingExplanation.Result(
                                    new FindingExplanation.Source(
                                            source.versionId(),
                                            source.node(),
                                            new FindingExplanation.Finding(
                                                    "Documentation",
                                                    "DERIVED",
                                                    "Saved component facts",
                                                    "Review the recommendation in context.")),
                                    prose,
                                    tag,
                                    documentation.version,
                                    List.copyOf(calls)));
                }
                var text =
                        run(
                                explanation,
                                source.finding(),
                                FindingExplanation.Text::check,
                                tag,
                                calls,
                                progress);
                return new Draft(
                        null,
                        null,
                        null,
                        null,
                        new FindingExplanation.Result(
                                source, text, tag, explanation.version, List.copyOf(calls)));
            }
            if (input.context().base() != null) {
                var plan =
                        run(
                                input.context().base().memory() != null
                                                && !input.context().base().memory().isEmpty()
                                        ? memoryPatch
                                        : patch,
                                ChangePlanning.brief(input),
                                pick -> ChangePlanning.validate(input, pick, tag, calls),
                                tag,
                                calls,
                                progress);
                return new Draft(null, null, null, plan);
            }
            var target = input.context().target();
            if (target != null) {
                var message =
                        new Modification(
                                input.prompt(),
                                target.revision(),
                                target.brokers().size(),
                                target.asyncLinks(),
                                target.retry() == null
                                        ? null
                                        : target.retry().get("maxAttempts") - 1,
                                input.context().sources().stream().map(Excerpt::of).toList());
                var review =
                        run(
                                modification,
                                message,
                                advice ->
                                        new Review(
                                                target,
                                                input.context()
                                                        .resolve(advice.source())
                                                        .reference(),
                                                advice.risk().recommendation,
                                                advice.risk().risk,
                                                modification.version,
                                                tag,
                                                List.copyOf(calls)),
                                tag,
                                calls,
                                progress);
                return new Draft(null, null, review);
            }
            var clauses = Classification.split(input.prompt());
            var requirements = run(extract, clauses, r -> r.extract(clauses), tag, calls, progress);
            var template =
                    input.context().sources().isEmpty()
                                    && !input.context().status().equals("DISABLED")
                            ? generate
                            : grounded;
            var validated =
                    run(
                            template,
                            new Brief(
                                    input.style(),
                                    requirements,
                                    input.context().sources().stream().map(Excerpt::of).toList()),
                            design -> Proposal.validateAndMap(design, input),
                            tag,
                            calls,
                            progress);
            var design = validated.design();
            return new Draft(
                    new Proposal(
                            1,
                            template.version,
                            tag,
                            window,
                            design.style(),
                            design.name(),
                            design.summary(),
                            requirements,
                            input.context(),
                            design.assumptions(),
                            design.risks(),
                            validated.graph(),
                            validated.warnings(),
                            List.copyOf(calls)),
                    null);
        } catch (ChangePlanning.NoMatchingChange abstained) {
            return new Draft(null, "NO_MATCHING_CHANGE");
        } catch (Rejected invalid) {
            return new Draft(null, "INVALID_DRAFT", null, null, null, null, invalid.issues);
        } catch (TimeoutException expired) {
            return new Draft(null, "MODEL_TIMEOUT");
        } catch (CancellationException stopped) {
            return new Draft(null, "CANCELLED");
        } catch (Exception unavailable) {
            if (unavailable instanceof InterruptedException) Thread.currentThread().interrupt();
            return new Draft(null, "MODEL_UNAVAILABLE");
        }
    }

    private static final class Rejected extends RuntimeException {
        final List<DraftIssue> issues;

        Rejected(List<DraftIssue> issues) {
            this.issues = List.copyOf(issues);
        }
    }

    private <T, R> R run(
            PromptSchema<T> template,
            Object payload,
            Function<T, R> validate,
            String tag,
            List<Call> calls,
            Consumer<String> progress)
            throws Exception {
        var format = template.format(payload);
        boolean architecture = payload instanceof Brief;
        String example = architecture ? template.resource("compact.txt") : "";
        int limit = architecture || template == decision || template == memoryPatch ? 2500 : 768;
        var issues = new ArrayList<DraftIssue>();
        EndpointRepair endpoints = null;
        String correction = "";
        String stage = template.name.toUpperCase(Locale.ROOT);
        for (int attempt = 1; attempt <= 2; attempt++) {
            progress.accept(attempt == 1 ? stage : "REPAIR_" + stage);
            var options =
                    OllamaChatOptions.builder()
                            .model(tag)
                            .temperature(0.0)
                            .seed(attempt)
                            .numThread(threads)
                            .numCtx(window)
                            .numPredict(limit)
                            .format(endpoints == null ? format : endpoints.format())
                            .build();
            var prompt =
                    new Prompt(
                            List.of(
                                    new SystemMessage(
                                            endpoints == null
                                                    ? template.system
                                                            + format
                                                            + "\n"
                                                            + example
                                                            + correction
                                                    : template.resource("system.txt")
                                                            + PromptSchema.resource(
                                                                    "repair/v1", "endpoints.txt")),
                                    new UserMessage(
                                            endpoints == null
                                                    ? JSON.writeValueAsString(payload)
                                                    : endpoints.data())),
                            options);
            long start = System.nanoTime();
            ChatResponse response;
            try {
                response = invoke(prompt, progress);
            } finally {
                metrics.timer("diagramforge.inference", "stage", template.name)
                        .record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
            }
            var usage = response.getMetadata().getUsage();
            Integer in = usage.getPromptTokens(), out = usage.getCompletionTokens();
            calls.add(
                    new Call(
                            template.name,
                            attempt,
                            in,
                            out,
                            (System.nanoTime() - start) / 1_000_000));
            if (in != null)
                metrics.counter("diagramforge.tokens", "direction", "input").increment(in);
            if (out != null)
                metrics.counter("diagramforge.tokens", "direction", "output").increment(out);
            progress.accept("VALIDATING_" + stage);
            var answer = response.getResult();
            String raw = answer == null ? null : answer.getOutput().getText();
            T parsed = null;
            try {
                parsed = template.parse(endpoints == null ? raw : endpoints.apply(raw));
                return validate.apply(parsed);
            } catch (PromptSchema.Invalid invalid) {
                if (parsed == null
                        && (out != null && out >= limit
                                || answer != null
                                        && "length"
                                                .equalsIgnoreCase(
                                                        answer.getMetadata().getFinishReason()))) {
                    invalid =
                            new PromptSchema.Invalid(
                                    DraftIssue.Code.OUTPUT_LIMIT,
                                    "$",
                                    "The response reached the token limit before a valid draft was"
                                        + " returned.");
                }
                issues.add(
                        new DraftIssue(
                                stage, attempt, invalid.code, invalid.path, invalid.getMessage()));
                metrics.counter(
                                "diagramforge.validation.rejections",
                                "stage",
                                template.name,
                                "reason",
                                invalid.code.name())
                        .increment();
                if (attempt == 2) throw new Rejected(issues);
                if (parsed instanceof Design design
                        && (invalid.code == DraftIssue.Code.MISSING_ENDPOINT
                                || invalid.code == DraftIssue.Code.SELF_LINK)) {
                    endpoints = EndpointRepair.plan(design, raw);
                }
                // Only schema-owned paths and validator guidance enter the system message.
                correction =
                        "\nRegenerate from the original input. Correct "
                                + invalid.path
                                + ". "
                                + invalid.getMessage();
                if (architecture) {
                    example = PromptSchema.resource("repair/v1", "generation.txt");
                    if (invalid.code == DraftIssue.Code.OUTPUT_LIMIT && in != null && in > 0) {
                        // Reserve context for the original prompt and repair guidance.
                        limit = Math.max(limit, Math.min(4096, window - in - 256));
                    }
                }
            }
        }
        throw new IllegalStateException();
    }

    private ChatResponse invoke(Prompt prompt, Consumer<String> progress) throws Exception {
        var future = inference.submit(() -> model.call(prompt));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeout);
        try {
            for (; ; ) {
                try {
                    return future.get(500, TimeUnit.MILLISECONDS);
                } catch (TimeoutException waiting) {
                    if (System.nanoTime() >= deadline) throw waiting;
                    progress.accept(
                            null); // Recheck cancellation without inserting a progress event.
                }
            }
        } finally {
            future.cancel(true);
        }
    }

    @PreDestroy
    void shutdown() {
        inference.shutdownNow();
    }
}
