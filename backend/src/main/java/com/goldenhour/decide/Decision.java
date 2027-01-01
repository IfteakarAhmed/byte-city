package com.goldenhour.decide;

import com.goldenhour.rules.Evidence;
import com.goldenhour.rules.EvidenceKind;
import com.goldenhour.rules.RuleChoice;
import java.util.List;
import java.util.stream.Stream;

/**
 * What we want to do about one account, and why. It is complete enough to save and to show as it is.
 *
 * <p>accountId is null when the decision is about the whole case. requests are the amounts to send one by
 * one. freezeId is set for a release. A FREEZE or RELEASE with something in missing is wanted but must wait.
 */
public record Decision(Action action, String accountId, long amount, List<Long> requests, String channel,
                       String freezeId, Level level, int score, List<Signal> signals, String documentId,
                       String quote, List<String> evidence, List<EvidenceKind> missing, List<Ask> ask,
                       String reason, List<String> unsure) {

    public enum Action {
        /** Freeze the amount. */
        FREEZE,
        /** Lift the freeze in freezeId. */
        RELEASE,
        /** Nothing more to ask for here. amount is what is on hold now, 0 while the bank has not answered. */
        KEEP,
        /** Make the freeze in freezeId permanent, or confirm it under a new rule. */
        CONFIRM,
        /** Ask again, so that the temporary freeze in freezeId does not end. */
        RENEW,
        /** Not sure enough: watch the account and ask. */
        WATCH,
        /** The holder is probably innocent: no freeze. */
        PROTECT,
        /** The stolen money is no longer here. */
        NOTHING_LEFT,
        /** We need an answer before we can decide. */
        ASK,
        /** Not a theft. */
        REJECT,
        /** The freeze stays. */
        REFUSE_RELEASE
    }

    public boolean ready() {
        return missing.isEmpty();
    }

    static Decision of(Action action, String accountId, long amount, String reason) {
        return new Decision(action, accountId, amount, List.of(), null, null, null, 0, List.of(), null, null,
                List.of(), List.of(), List.of(), reason, List.of());
    }

    Decision scored(Score s) {
        return new Decision(action, accountId, amount, requests, channel, freezeId, s.level(), s.points(),
                s.signals(), documentId, quote, evidence, missing, ask, reason, join(unsure, s.unsure()));
    }

    Decision under(RuleChoice c) {
        return new Decision(action, accountId, amount, c.requests(), c.channel(), freezeId, level, score, signals,
                c.card().documentId(), c.card().quote(), evidence, c.missing(), ask, reason,
                join(unsure, c.unsure()));
    }

    Decision lifting(String freeze) {
        return new Decision(action, accountId, amount, requests, channel, freeze, level, score, signals, documentId,
                quote, evidence, missing, ask, reason, unsure);
    }

    Decision with(List<Evidence> held) {
        return new Decision(action, accountId, amount, requests, channel, freezeId, level, score, signals,
                documentId, quote, held.stream().map(Evidence::id).distinct().toList(), missing, ask, reason, unsure);
    }

    Decision asking(List<Ask> questions) {
        return new Decision(action, accountId, amount, requests, channel, freezeId, level, score, signals,
                documentId, quote, evidence, missing, join(ask, questions), reason, unsure);
    }

    Decision unsureAbout(List<String> doubts) {
        return new Decision(action, accountId, amount, requests, channel, freezeId, level, score, signals,
                documentId, quote, evidence, missing, ask, reason, join(unsure, doubts));
    }

    private static <T> List<T> join(List<T> a, List<T> b) {
        return Stream.concat(a.stream(), b.stream()).distinct().toList();
    }
}
