package dev.diagramforge.ai;

import java.util.*;

final class DecisionDraft {
    record Target(UUID versionId, UUID nodeId, String name, String type, String technology) {}

    record Text(
            String title,
            String context,
            String decision,
            String rationale,
            String alternatives,
            String benefits,
            String tradeOffs,
            String constraints) {
        Text check() {
            if (List.of(
                            title,
                            context,
                            decision,
                            rationale,
                            alternatives,
                            benefits,
                            tradeOffs,
                            constraints)
                    .stream()
                    .anyMatch(s -> s.isBlank() || s.codePoints().anyMatch(Character::isISOControl)))
                throw new PromptSchema.Invalid("Use plain, nonempty statements");
            return this;
        }
    }

    record Result(
            Target target,
            Text suggestion,
            String model,
            String promptVersion,
            List<Proposal.Call> calls) {}
}
