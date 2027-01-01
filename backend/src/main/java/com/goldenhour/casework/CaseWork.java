package com.goldenhour.casework;

import com.goldenhour.city.ActionType;
import com.goldenhour.decide.Decision;
import com.goldenhour.decide.FreezeState;
import com.goldenhour.decide.Story;
import com.goldenhour.engine.ActionLog;
import com.goldenhour.engine.CaseEvaluator;
import com.goldenhour.engine.CaseRef;
import com.goldenhour.engine.Intent;
import com.goldenhour.engine.Plan;
import com.goldenhour.engine.Run;
import com.goldenhour.engine.Runs;
import com.goldenhour.engine.Timers;
import com.goldenhour.explain.CallerWords;
import java.util.ArrayList;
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
    private final CaseStore store;
    private final ReleaseWork releases;

    CaseWork(Runs runs, FactLoader loader, RuleBooks books, ActionLog actions, Journal journal, Timers timers,
             WorkProperties work, CaseStore store, ReleaseWork releases) {
        this.store = store;
        this.releases = releases;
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
        String type = store.type(ref);
        if (run.cityNow() == null || type == null) {
            return Plan.NOTHING;
        }
        if (actions.ofCase(ref).stream().anyMatch(a -> "BASIS_INVALID".equals(a.reason()))) {
            books.refresh(run);
        }
        if (type.equals("RELEASE")) {
            return releases.evaluate(run, ref);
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
        return closing.isPresent() ? new Plan(List.of(), lastNotes(facts, closing.get().outcome()), closing)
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
                closingWords(f, result.name(), f.tellDetails()), Report.toBank(f, decisions, result), Closer.evidence(f)));
    }

    private static String closingWords(Facts f, String outcome, boolean details) {
        return CallerWords.closed(f.language(), outcome, why(f), details, Closer.saved(f), f.loss(),
                f.freezes().stream().anyMatch(o -> o.state().temporary()));
    }

    /**
     * The closing text goes to everyone in the case. When someone else also wrote, it names no amounts, so the owner
     * gets them in a reply to their own message, sent before the case closes.
     */
    static List<Plan.Note> lastNotes(Facts f, String outcome) {
        List<Plan.Note> notes = new ArrayList<>(receivedNotes(f));
        if (f.theft().ownerConfirmed() && !f.others().isEmpty()) {
            notes.add(new Plan.Note("NOTE:CLOSED", f.firstMessage(), closingWords(f, outcome, true)));
        }
        return notes;
    }

    private static List<Plan.Note> receivedNotes(Facts f) {
        return f.others().stream().map(message -> new Plan.Note("NOTE:RECEIVED:" + message, message,
                CallerWords.received(f.language()))).toList();
    }

    private static String why(Facts f) {
        Story.Kind kind = f.theft().story().kind();
        boolean found = !f.theft().thefts().isEmpty();
        return kind == Story.Kind.WRONG_NUMBER || kind == Story.Kind.DISPUTE ? kind.name() : found ? "" : "NOT_FOUND";
    }

    /**
     * Someone who does not own the money hears at once that the report arrived. The owner hears once everything we
     * can still reach is held, so they do not wait for the end.
     */
    private static List<Plan.Note> notes(Facts f, List<Decision> decisions) {
        List<Plan.Note> notes = new ArrayList<>(receivedNotes(f));
        boolean moreToDo = decisions.stream().anyMatch(d -> d.action() == Decision.Action.FREEZE
                || d.action() == Decision.Action.WATCH)
                || f.actions().stream().anyMatch(a -> a.open() && a.type() == ActionType.REQUEST_FREEZE)
                || f.freezes().stream().anyMatch(o -> o.state().status() == FreezeState.Status.STARTING);
        long held = f.freezes().stream().filter(OwnFreeze::holds).mapToLong(o -> o.state().amount()).sum();
        if (moreToDo || held == 0 || !f.theft().ownerConfirmed()) {
            return notes;
        }
        boolean forNow = f.freezes().stream().anyMatch(o -> o.holds() && o.state().temporary());
        notes.add(forNow
                ? new Plan.Note("NOTE:HELD", f.firstMessage(), CallerWords.moneyHeldForNow(f.language(), true, held))
                : new Plan.Note("NOTE:SAFE", f.firstMessage(), CallerWords.moneySafe(f.language(), true, held, f.loss())));
        return notes;
    }
}
