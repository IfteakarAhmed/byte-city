package com.goldenhour.casework;

import com.goldenhour.city.ActionType;
import com.goldenhour.decide.Ask;
import com.goldenhour.decide.Decision;
import com.goldenhour.decide.FreezeState;
import com.goldenhour.decide.Level;
import com.goldenhour.rules.Evidence;
import com.goldenhour.rules.EvidenceKind;
import com.goldenhour.rules.RuleChoice;
import com.goldenhour.rules.RuleQuery;
import com.goldenhour.trace.Place;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** What our freezes need after they were placed: confirm, renew, or let go. Pure. */
final class FreezeCare {
    private final WorkProperties work;

    FreezeCare(WorkProperties work) {
        this.work = work;
    }

    List<Decision> decide(Facts f) {
        List<Decision> wanted = new ArrayList<>();
        for (OwnFreeze freeze : f.freezes()) {
            FreezeState state = freeze.state();
            boolean underReview = state.status() == FreezeState.Status.UNDER_REVIEW;
            boolean temporary = state.temporary() && state.status() == FreezeState.Status.ACTIVE;
            if ((underReview || temporary) && !changing(f, state.freezeId())) {
                about(f, freeze, underReview).ifPresent(wanted::add);
            }
        }
        return wanted;
    }

    private static boolean changing(Facts f, String freezeId) {
        return f.waitingFor(ActionType.CONFIRM_FREEZE, "freeze_id", freezeId)
                || f.waitingFor(ActionType.RELEASE_FREEZE, "freeze_id", freezeId);
    }

    private Optional<Decision> about(Facts f, OwnFreeze freeze, boolean underReview) {
        FreezeState state = freeze.state();
        Optional<Decision> verdict = f.outcome().decisions().stream()
                .filter(d -> state.accountId().equals(d.accountId())).findFirst();
        if (verdict.isEmpty() || verdict.get().action() == Decision.Action.RELEASE) {
            return Optional.empty();
        }
        Decision now = verdict.get();
        boolean leaving = f.outcome().trace().place(state.accountId()).map(Place::left).orElse(0L) > 0
                && f.theft().ownerConfirmed();
        boolean stillSure = now.level() == Level.HIGH || leaving;
        boolean endsSoon = freeze.endsAt() != null && !f.now().isBefore(freeze.endsAt().minusMinutes(work.renewBefore()));
        List<Evidence> held = evidence(f, state);
        RuleQuery query = new RuleQuery(freeze.bank(), state.amount(), f.now(), held, false);

        if (!stillSure && !underReview) {
            return endsSoon ? Optional.of(decision(Decision.Action.RELEASE, state, now, f.book().release(query), held,
                    "We are no longer sure enough, so we let the temporary freeze go on purpose")) : Optional.empty();
        }
        RuleChoice confirm = f.book().confirm(query, state.temporary());
        if (!confirm.ready() && endsSoon && freeze.endsAt() != null) {
            return Optional.of(decision(Decision.Action.RENEW, state, now, temporaryRule(f, query), held,
                    "The temporary freeze ends soon and we cannot confirm it yet, so we ask for it again"));
        }
        return Optional.of(decision(Decision.Action.CONFIRM, state, now, confirm, held, underReview
                ? "The rule behind this freeze changed, so it must be confirmed under the new one"
                : "Only a confirmed freeze holds the money for good"));
    }

    /** The rule the freeze was made under. With more evidence the book could now prefer the permanent route. */
    private static RuleChoice temporaryRule(Facts f, RuleQuery q) {
        return f.book().freeze(new RuleQuery(q.bank(), q.amount(), q.at(),
                q.evidence().stream().filter(e -> e.kind() != EvidenceKind.POLICE_REPORT).toList(), true));
    }

    private static Decision decision(Decision.Action action, FreezeState state, Decision now, RuleChoice rule,
                                     List<Evidence> held, String reason) {
        List<Ask> ask = rule.missing().stream().flatMap(FreezeCare::question).toList();
        List<String> unsure = Stream.concat(now.unsure().stream(),
                Stream.concat(rule.unsure().stream(), Stream.ofNullable(rule.blocked()))).distinct().toList();
        return new Decision(action, state.accountId(), state.amount(), List.of(state.amount()), rule.channel(),
                state.freezeId(), now.level(), now.score(), now.signals(),
                rule.card() == null ? null : rule.card().documentId(), rule.card() == null ? null : rule.card().quote(),
                held.stream().map(Evidence::id).distinct().toList(), rule.missing(), ask, reason, unsure);
    }

    private static Stream<Ask> question(EvidenceKind kind) {
        return switch (kind) {
            case STATEMENT -> Stream.of(Ask.HOW_IT_HAPPENED);
            case POLICE_REPORT -> Stream.of(Ask.POLICE_REPORT);
            case TRACE, ACCOUNT_CHECK, APPROVAL -> Stream.empty();
        };
    }

    private static List<Evidence> evidence(Facts f, FreezeState state) {
        String account = state.accountId();
        Stream<String> refs = Stream.concat(state.refs().stream().sorted(),
                f.outcome().trace().place(account).stream().flatMap(p -> p.refs().stream())).distinct();
        Stream<Evidence> check = f.theft().holders().containsKey(account)
                ? Stream.of(Evidence.of(account, EvidenceKind.ACCOUNT_CHECK, account)) : Stream.empty();
        return Stream.of(refs.map(ref -> Evidence.of(ref, EvidenceKind.TRACE, account)), check,
                f.theft().evidence().stream().filter(e -> e.about(account))).flatMap(s -> s).toList();
    }
}
