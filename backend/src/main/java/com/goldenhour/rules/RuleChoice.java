package com.goldenhour.rules;

import java.util.List;

/**
 * The rule to cite and how to ask. requests are the amounts to send, more than one when the rule wants a
 * split. channel is null unless the rule asks for it. blocked says why no request may be sent at all.
 */
public record RuleChoice(Card card, List<Long> requests, String channel, List<EvidenceKind> missing,
                         String blocked, List<String> unsure) {

    static RuleChoice blocked(Card card, String reason) {
        return new RuleChoice(card, List.of(), null, List.of(), reason, List.of());
    }

    public boolean ready() {
        return blocked == null && missing.isEmpty();
    }
}
