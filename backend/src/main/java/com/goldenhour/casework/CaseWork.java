package com.goldenhour.casework;

import com.goldenhour.city.ActionType;
import com.goldenhour.decide.Decision;
import com.goldenhour.decide.FreezeState;
import com.goldenhour.engine.ActionLog;
import com.goldenhour.engine.CaseEvaluator;
import com.goldenhour.engine.CaseRef;
import com.goldenhour.engine.Intent;
import com.goldenhour.engine.Plan;
import com.goldenhour.engine.Run;
import com.goldenhour.engine.Runs;
import com.goldenhour.engine.Timers;
import com.goldenhour.explain.CallerWords;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/** evaluate(case): load facts, trace, decide, and say what is still missing. */
@Component
class CaseWork implements CaseEvaluator {
    private final Runs runs;
    private final FactLoader loader;
    private final RuleBooks books;
    private final ActionLog actions;
    private final Journal journal;
    private final Timers timers;
    private final WorkProperties work;
    private final FreezeCare care;

    CaseWork(Runs runs, FactLoader loader, RuleBooks books, ActionLog actions, Journal journal, Timers timers,
             WorkProperties work) {
        this.runs = runs;
        this.loader = loader;
        this.books = books;
        this.actions = actions;
        this.journal = journal;
        this.timers = timers;
        this.work = work;
        this.care = new FreezeCare(work);
    }

    @Override
    public Plan evaluate(CaseRef ref) {
        Run run = runs.get(ref.runKey());
        if (run.cityNow() == null) {
            return Plan.NOTHING;
        }
        if (actions.ofCase(ref).stream().anyMatch(a -> "BASIS_INVALID".equals(a.reason()))) {
            books.refresh(run);
        }
        Optional<Facts> loaded = loader.load(run, ref);
        if (loaded.isEmpty()) {
            return Plan.NOTHING;
        }
        Facts facts = loaded.get();
        List<Decision> decisions = withCare(facts);
        journal.decisions(ref, facts, decisions);
        journal.accounts(ref, facts, decisions).forEach(other -> timers.set(other, "report-" + ref.caseId(), facts.now()));
        Planner.wakeUps(work, facts).forEach(at -> timers.set(ref, "look-" + at.toInstant(), at));

        if (facts.duplicateOf() != null) {
            return new Plan(List.of(), List.of(), closing(facts, decisions, List.of()));
        }
        List<Intent> missing = Planner.plan(work, facts, decisions);
        Optional<Plan.Closing> closing = closing(facts, decisions, missing);
        journal.status(ref, facts, missing);
        return closing.isPresent() ? new Plan(List.of(), List.of(), closing)
                : new Plan(missing, notes(facts, decisions), Optional.empty());
    }

    @Override
    public void record(CaseRef ref) {
        journal.record(ref, runs.get(ref.runKey()).cityNow());
    }

    /** What a freeze needs now says more than "keep it". */
    private List<Decision> withCare(Facts facts) {
        List<Decision> wanted = care.decide(facts);
        Set<String> accounts = wanted.stream().map(Decision::accountId).collect(Collectors.toSet());
        return Stream.concat(facts.outcome().decisions().stream().filter(d -> d.action() != Decision.Action.KEEP
                && d.action() != Decision.Action.WATCH || !accounts.contains(d.accountId())), wanted.stream()).toList();
    }

    private Optional<Plan.Closing> closing(Facts f, List<Decision> decisions, List<Intent> missing) {
        return Closer.close(work, f, decisions, missing).map(result -> new Plan.Closing(result.name(),
                CallerWords.closed(result.name(), f.theft().ownerConfirmed(), Closer.saved(f), f.loss(),
                        f.freezes().stream().anyMatch(o -> o.state().temporary())),
                Report.toBank(f, decisions, result), Closer.evidence(f)));
    }

    /** One note when everything we can still reach is held, so the caller does not wait for the end. */
    private static List<Plan.Note> notes(Facts f, List<Decision> decisions) {
        boolean moreToDo = decisions.stream().anyMatch(d -> d.action() == Decision.Action.FREEZE
                || d.action() == Decision.Action.WATCH)
                || f.actions().stream().anyMatch(a -> a.open() && a.type() == ActionType.REQUEST_FREEZE)
                || f.freezes().stream().anyMatch(o -> o.state().status() == FreezeState.Status.STARTING);
        long held = f.freezes().stream().filter(OwnFreeze::holds).mapToLong(o -> o.state().amount()).sum();
        if (moreToDo || held == 0) {
            return List.of();
        }
        boolean owner = f.theft().ownerConfirmed();
        boolean forNow = f.freezes().stream().anyMatch(o -> o.holds() && o.state().temporary());
        return List.of(forNow ? new Plan.Note("NOTE:HELD", f.firstMessage(), CallerWords.moneyHeldForNow(owner, held))
                : new Plan.Note("NOTE:SAFE", f.firstMessage(), CallerWords.moneySafe(owner, held, f.loss())));
    }
}
