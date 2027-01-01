package com.goldenhour.casework;

import com.goldenhour.city.ActionType;
import com.goldenhour.decide.Ask;
import com.goldenhour.decide.Decision;
import com.goldenhour.decide.FreezeState;
import com.goldenhour.decide.Level;
import com.goldenhour.engine.Action;
import com.goldenhour.engine.Intent;
import com.goldenhour.rules.Evidence;
import com.goldenhour.trace.Place;
import com.goldenhour.trace.Trace;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/** When a case ends, and how. Pure. */
final class Closer {
    private static final Set<Decision.Action> NOTHING_TO_DO = EnumSet.of(Decision.Action.PROTECT,
            Decision.Action.NOTHING_LEFT, Decision.Action.REJECT);
    private static final Set<ActionType> CHANGES_MONEY = EnumSet.of(ActionType.REQUEST_FREEZE,
            ActionType.CONFIRM_FREEZE, ActionType.RELEASE_FREEZE);

    enum Result {RECOVERED, PARTIAL, LOST, REJECTED, DUPLICATE}

    private Closer() {
    }

    static Optional<Result> close(WorkProperties work, Facts f, List<Decision> decisions, List<Intent> missing) {
        if (f.duplicateOf() != null) {
            return Optional.of(Result.DUPLICATE);
        }
        if (notATheft(decisions) && !held(f) && f.actions().stream()
                .noneMatch(a -> a.open() && CHANGES_MONEY.contains(a.type()))) {
            return Optional.of(Result.REJECTED);
        }
        boolean ending = !f.now().isBefore(f.endsAt().minusMinutes(work.closeBefore()));
        boolean done = ending ? !worthWaiting(work, f) : settled(f, decisions, missing);
        return done ? Optional.of(result(f, decisions)) : Optional.empty();
    }

    /** At the end, only an answer that still comes in time can change the money. */
    private static boolean worthWaiting(WorkProperties work, Facts f) {
        OffsetDateTime last = f.endsAt().minusMinutes(work.lastClose());
        return f.now().isBefore(last) && f.actions().stream().anyMatch(a -> a.open() && CHANGES_MONEY.contains(a.type())
                && a.readyAt() != null && !a.readyAt().isAfter(last));
    }

    /** A case with a freeze stays open, because a rule change can put it under review until the end. */
    private static boolean settled(Facts f, List<Decision> decisions, List<Intent> missing) {
        if (held(f) || f.filesWaiting() || !missing.isEmpty() || f.actions().stream().anyMatch(Action::open) || decisions.isEmpty()) {
            return false;
        }
        // Nothing more will come: we asked everything we wanted to know, and it did not help.
        if (decisions.stream().allMatch(d -> d.action() == Decision.Action.ASK)) {
            return decisions.stream().flatMap(d -> d.ask().stream()).allMatch(f.answered()::contains);
        }
        Trace trace = f.outcome().trace();
        return f.answered().contains(Ask.HOW_IT_HAPPENED) && f.outcome().toLookUp().isEmpty() && trace.outOfSight() == 0
                && decisions.stream().allMatch(d -> NOTHING_TO_DO.contains(d.action()));
    }

    private static boolean held(Facts f) {
        return f.freezes().stream().map(o -> o.state().status())
                .anyMatch(s -> s != FreezeState.Status.LAPSED && s != FreezeState.Status.RELEASED);
    }

    private static boolean notATheft(List<Decision> decisions) {
        return !decisions.isEmpty() && decisions.stream().allMatch(d -> d.action() == Decision.Action.REJECT);
    }

    /** Only a permanent, active freeze counts when the run ends. */
    static long saved(Facts f) {
        return f.freezes().stream().filter(OwnFreeze::permanentlyActive).mapToLong(o -> o.state().amount()).sum();
    }

    private static Result result(Facts f, List<Decision> decisions) {
        long saved = saved(f);
        if (saved > 0) {
            return saved >= f.loss() ? Result.RECOVERED : Result.PARTIAL;
        }
        // Money that we never found to be stolen was not lost by us.
        if (!decisions.isEmpty() && decisions.stream()
                .allMatch(d -> d.action() == Decision.Action.REJECT || d.action() == Decision.Action.ASK)) {
            return Result.REJECTED;
        }
        Trace trace = f.outcome().trace();
        boolean moneyGone = trace.cashedOut() + trace.outOfSight() > 0
                || trace.places().stream().mapToLong(Place::left).sum() > 0;
        boolean suspected = decisions.stream().anyMatch(d -> d.level() == Level.HIGH);
        return f.loss() > 0 && (moneyGone || suspected) ? Result.LOST : Result.REJECTED;
    }

    static List<String> evidence(Facts f) {
        Stream<String> transfers = f.outcome().trace().places().stream().flatMap(p -> p.refs().stream());
        Stream<String> accounts = f.outcome().trace().places().stream().map(Place::accountId)
                .filter(a -> f.theft().holders().containsKey(a));
        return Stream.of(transfers, accounts, f.theft().evidence().stream().map(Evidence::id)).flatMap(s -> s)
                .distinct().toList();
    }
}
