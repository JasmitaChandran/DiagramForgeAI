package dev.diagramforge.ai;

import dev.diagramforge.ai.Proposal.*;

import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A citation establishes provenance. Separate rules recognize a much narrower set of hard
 * requirements.
 */
record Grounding(
        Context context,
        List<Source> messaging,
        Map<String, Integer> retry,
        List<String> warnings) {
    private static final List<String> WORDS =
            List.of(
                    "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
                    "ten");
    private static final Pattern RETRY =
            Pattern.compile(
                    "(?i)\\b("
                            + String.join("|", WORDS)
                            + "|\\d{1,3})\\s+(?:retry attempts?|retries)\\b");
    private static final Pattern ASYNC = Pattern.compile("(?i)\\basync(?:hronous(?:ly)?)?\\b");
    private static final Pattern SYNC = Pattern.compile("(?i)\\bsync(?:hronous(?:ly)?)?\\b");
    private static final Pattern REQUIRED =
            Pattern.compile("(?i)\\b(must|shall|required|requires?)\\b");
    private static final Pattern DENY =
            Pattern.compile("(?i)\\b(must not|shall not|do not|never|prohibit(?:ed)?)\\b");

    static Integer retryCount(String prompt) {
        var matcher = RETRY.matcher(prompt);
        if (!matcher.find()) return null;
        String count = matcher.group(1).toLowerCase(Locale.ROOT);
        return WORDS.contains(count) ? WORDS.indexOf(count) : Integer.parseInt(count);
    }

    static Grounding inspect(Context ctx, String prompt) {
        var messages = new ArrayList<Source>();
        var warnings = new ArrayList<String>();
        var counts = new TreeSet<Integer>();
        var brokers = new TreeSet<String>();
        boolean async = false, sync = false;
        for (var s : ctx.sources()) {
            String text = s.excerpt();
            if (REQUIRED.matcher(text).find()
                    && !DENY.matcher(text).find()
                    && ASYNC.matcher(text).find()
                    && text.matches(
                            "(?is).*\\b(messag\\w*|deliver\\w*|notifications?|broker|queue|events?)\\b.*"))
                messages.add(s);
        }
        for (var text :
                Stream.concat(Stream.of(prompt), ctx.sources().stream().map(Source::excerpt))
                        .toList()) {
            if (DENY.matcher(text).find()) {
                if (ASYNC.matcher(text).find()) sync = true;
                continue;
            }
            async |= ASYNC.matcher(text).find();
            sync |= SYNC.matcher(text).find();
            var matcher = RETRY.matcher(text);
            while (matcher.find()) {
                String count = matcher.group(1).toLowerCase(Locale.ROOT);
                counts.add(WORDS.contains(count) ? WORDS.indexOf(count) : Integer.parseInt(count));
            }
            if (REQUIRED.matcher(text).find())
                for (String name : List.of("kafka", "rabbitmq", "nats"))
                    if (text.toLowerCase(Locale.ROOT).contains(name)) brokers.add(name);
        }
        if (async && sync) warnings.add("CONFLICTING_DELIVERY_MODES");
        if (counts.size() > 1) warnings.add("CONFLICTING_RETRY_COUNTS");
        if (brokers.size() > 1) warnings.add("CONFLICTING_BROKER_REQUIREMENTS");
        if (!counts.isEmpty() && counts.last() > 9) warnings.add("RETRY_LIMIT_EXCEEDED");
        Map<String, Integer> retry = null;
        if (warnings.isEmpty()
                && counts.size() == 1
                && messages.stream().anyMatch(s -> RETRY.matcher(s.excerpt()).find())) {
            int count = counts.first();
            retry = Map.of("maxAttempts", count + 1, "backoffMs", count == 0 ? 0 : 1000);
        }
        return new Grounding(ctx, messages, retry, warnings);
    }

    List<Reference> references(Component node, String sourcePath) {
        var refs = new LinkedHashSet<Source>();
        if (!node.source().isEmpty()) refs.add(context.resolve(node.source(), sourcePath));
        if (node.type().equals("MESSAGE_BROKER")) refs.addAll(messaging);
        context.sources().stream().filter(s -> mandates(s, node)).forEach(refs::add);
        return refs.stream().map(Source::reference).toList();
    }

    private boolean mandates(Source source, Component node) {
        return source.excerpt()
                .matches(
                        "(?is).*\\b(must|shall|required to)\\s+(use|adopt|run)\\s+"
                                + Pattern.quote(node.technology())
                                + "\\b.*");
    }

    Map<String, String> labels(Component node) {
        boolean documented = context.sources().stream().anyMatch(s -> mandates(s, node));
        return Map.of("technologyBasis", documented ? "DOCUMENT_REQUIREMENT" : "AI_RECOMMENDATION");
    }

    Decision decision(List<UUID> ids) {
        String rationale = "The cited source calls for asynchronous messaging.";
        if (retry != null)
            rationale +=
                    " Use "
                            + (retry.get("maxAttempts") - 1)
                            + " retries after the initial attempt. "
                            + "The backoff is an AI recommendation.";
        return new Decision(
                UUID.randomUUID(),
                "Asynchronous delivery" + (retry == null ? "" : " and retries"),
                rationale,
                "PROPOSED",
                ids,
                messaging.stream().map(Source::reference).toList());
    }
}
