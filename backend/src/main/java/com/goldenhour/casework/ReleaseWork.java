package com.goldenhour.casework;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.ActionType;
import com.goldenhour.city.CityClient;
import com.goldenhour.city.CityData;
import com.goldenhour.city.CityException;
import com.goldenhour.city.NewAction;
import com.goldenhour.decide.Ask;
import com.goldenhour.decide.Decision;
import com.goldenhour.decide.FreezeState;
import com.goldenhour.decide.ReleaseCase;
import com.goldenhour.decide.ReleaseDecider;
import com.goldenhour.engine.Action;
import com.goldenhour.engine.ActionLog;
import com.goldenhour.engine.CaseRef;
import com.goldenhour.engine.Intent;
import com.goldenhour.engine.Plan;
import com.goldenhour.engine.Run;
import com.goldenhour.engine.Timers;
import com.goldenhour.explain.CallerWords;
import com.goldenhour.explain.Language;
import com.goldenhour.explain.Words;
import com.goldenhour.rules.Evidence;
import com.goldenhour.rules.EvidenceKind;
import com.goldenhour.rules.RuleBook;
import com.goldenhour.trace.Entry;
import com.goldenhour.understand.AnswerReader;
import com.goldenhour.understand.MessageReader;
import com.goldenhour.understand.MessageReading;
import com.goldenhour.understand.Text;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** A request to lift a hold. Who is asking is checked first, then the story against the records. */
@Component
class ReleaseWork {
    private static final Logger log = LoggerFactory.getLogger(ReleaseWork.class);
    private static final Duration RECENT = Duration.ofDays(30);
    private static final int MOST_REFUSALS = 2;
    private static final Pattern NOT_A_NAME = Pattern.compile("md|mohammad|mohammed|muhammad|mst|mosammat|mr|mrs|ms|"
            + "store|shop|traders?|enterprise|general|brothers|the|and");

    private final CaseStore store;
    private final ActionLog actions;
    private final AccountReader accounts;
    private final CityClient city;
    private final Readings readings;
    private final ReleaseDecider decider;
    private final RuleBooks books;
    private final Journal journal;
    private final Timers timers;
    private final WorkProperties work;
    private final JdbcClient db;

    ReleaseWork(CaseStore store, ActionLog actions, AccountReader accounts, CityClient city, Readings readings,
                ReleaseDecider decider, RuleBooks books, Journal journal, Timers timers, WorkProperties work,
                JdbcClient db) {
        this.store = store;
        this.actions = actions;
        this.accounts = accounts;
        this.city = city;
        this.readings = readings;
        this.decider = decider;
        this.books = books;
        this.journal = journal;
        this.timers = timers;
        this.work = work;
        this.db = db;
    }

    private record Held(AccountReader.Read read, CityData.Freeze freeze) {
    }

    private record Request(Run run, CaseRef ref, Set<String> own, String customer, String messageId,
                           MessageReading reading, List<Action> sent, Answers answers) {
        Language language() {
            return reading.language();
        }
    }

    Plan evaluate(Run run, CaseRef ref) {
        List<JsonNode> messages = store.messages(ref);
        if (messages.isEmpty()) {
            return Plan.NOTHING;
        }
        JsonNode first = messages.getFirst();
        Set<String> own = new LinkedHashSet<>();
        first.path("customer").path("accounts").forEach(a -> own.add(a.asText()));
        List<Action> sent = actions.ofCase(ref);
        Request request = new Request(run, ref, own, first.path("customer").path("id").asText(),
                first.path("id").asText(), readings.message(run, first), sent,
                Answers.of(sent, store.callerUpdates(ref)));
        for (int left = work.closeBefore(); left >= work.lastClose(); left--) {
            OffsetDateTime at = run.endsAt().minusMinutes(left);
            if (at.isAfter(run.cityNow())) {
                timers.set(ref, "look-" + at.toInstant(), at);
            }
        }

        if (sent.stream().anyMatch(a -> a.type() == ActionType.RELEASE_FREEZE && a.state() == Action.State.DONE)) {
            boolean owner = sent.stream().noneMatch(a -> a.type() == ActionType.SEND_CODE);
            return close("RELEASED", CallerWords.released(request.language(), owner),
                    "The hold was released after the caller was checked and their story agreed with the records.",
                    releaseEvidence(sent));
        }
        Optional<Held> held = held(request, messages);
        if (held.isEmpty()) {
            return close("REJECTED", CallerWords.noHold(request.language()),
                    "We found no hold on the account the caller asked about.", List.of());
        }
        return decide(request, held.get());
    }

    private Plan decide(Request r, Held held) {
        CityData.Freeze live = held.freeze();
        String account = live.accountId();
        boolean owner = r.customer().equals(held.read().holder().customerId()) || r.own().contains(account);
        RuleBook book = books.of(r.run().runKey());
        ReleaseCase facts = facts(r, held, owner);
        Decision decision = decider.decide(facts, book);
        journal.decision(r.ref(), r.run().cityNow(), held.read().holder().bank(), decision, List.of());
        journal.releaseAccount(r.ref(), held.read(), live, decision, owner);
        status(r.ref(), decision);

        List<Intent> intents = new ArrayList<>();
        boolean waiting = r.sent().stream().anyMatch(Action::open);
        if (decision.action() == Decision.Action.RELEASE && decision.ready()) {
            long refused = r.sent().stream().filter(a -> a.type() == ActionType.RELEASE_FREEZE
                    && a.state() == Action.State.REJECTED).count();
            boolean open = r.sent().stream().anyMatch(a -> a.type() == ActionType.RELEASE_FREEZE && a.open());
            if (!open && refused < MOST_REFUSALS) {
                add(intents, r, "RELEASE:" + live.freezeId() + ":" + (refused + 1),
                        new NewAction.ReleaseFreeze(live.freezeId(), decision.reason(), decision.evidence()));
            }
        } else if (decision.action() != Decision.Action.REFUSE_RELEASE) {
            decision.ask().forEach(ask -> ask(intents, r, ask, account));
        }
        boolean ending = !r.run().cityNow().isBefore(r.run().endsAt().minusMinutes(work.closeBefore()));
        boolean releasing = r.sent().stream().anyMatch(a -> a.type() == ActionType.RELEASE_FREEZE && a.open());
        boolean over = decision.action() == Decision.Action.REFUSE_RELEASE || intents.isEmpty() && !waiting
                || ending && !releasing;
        if (over) {
            String why = decision.action() == Decision.Action.REFUSE_RELEASE ? Report.reason(decision)
                    : "We could not finish the checks that a release needs, so the money stays on hold.";
            return close("RELEASE_REFUSED", CallerWords.releaseRefused(r.language(), owner),
                    Words.tk(live.amount()) + " in " + Words.accountAt(account, held.read().holder().bank())
                            + " stays on hold. " + why, decision.evidence());
        }
        return new Plan(intents, List.of(), Optional.empty());
    }

    /** A code is sent to the account's phone before we ask the caller for it. */
    private void ask(List<Intent> intents, Request r, Ask ask, String account) {
        if (r.answers().settled().contains(ask)
                || Duration.between(r.run().cityNow(), r.run().endsAt()).toMinutes() <= work.askTakes()) {
            return;
        }
        if (ask == Ask.ONE_TIME_CODE) {
            List<Action> codes = r.sent().stream().filter(a -> a.type() == ActionType.SEND_CODE).toList();
            if (codes.isEmpty()) {
                add(intents, r, "SEND_CODE:" + account, new NewAction.SendCode(account));
                return;
            }
            if (codes.getLast().state() != Action.State.DONE) {
                return;
            }
        }
        add(intents, r, "ASK:" + ask, new NewAction.AskCaller(ask.name(), r.messageId()));
    }

    private static void add(List<Intent> intents, Request r, String key, NewAction action) {
        if (r.sent().stream().noneMatch(a -> a.intentKey().equals(key))) {
            intents.add(new Intent(key, action));
        }
    }

    private ReleaseCase facts(Request r, Held held, boolean owner) {
        CityData.Freeze live = held.freeze();
        CaseStore.FreezeRow row = store.freezesOfRun(r.ref()).stream()
                .filter(f -> f.freezeId().equals(live.freezeId())).findFirst().orElse(null);
        FreezeState freeze = new FreezeState(live.freezeId(), live.accountId(), live.amount(),
                FreezeState.Status.valueOf(live.status()), "TEMPORARY".equals(live.kind()), live.basis(), false,
                row == null ? Set.of() : row.refs(), row == null ? null : row.frozenAt(), null);
        List<Evidence> evidence = r.answers().given().stream()
                .map(g -> Evidence.of(g.evidenceId(), EvidenceKind.STATEMENT, null)).toList();
        Set<String> trail = store.suspects(r.run().runKey());
        trail.remove(live.accountId());
        ReleaseCase.Caller caller = new ReleaseCase.Caller(owner ? held.read().holder().customerId() : r.customer(),
                codeCorrect(r), activityCorrect(r, held.read()));
        return new ReleaseCase(caller, held.read().holder(), held.read().ledger(), freeze, source(r, held, freeze),
                store.stolenRefs(r.run().runKey()), trail, evidence, r.run().cityNow());
    }

    /** Null until the caller answered. */
    private static Boolean codeCorrect(Request r) {
        if (!r.answers().settled().contains(Ask.ONE_TIME_CODE)) {
            return null;
        }
        String code = r.sent().stream().filter(a -> a.type() == ActionType.SEND_CODE && a.result() != null)
                .map(a -> a.result().path("code").asText("")).filter(c -> !c.isEmpty()).findFirst().orElse(null);
        if (code == null) {
            return false;
        }
        return r.answers().to(Ask.ONE_TIME_CODE).stream().anyMatch(g -> Pattern
                .compile("(?<!\\d)" + Pattern.quote(code) + "(?!\\d)")
                .matcher(Text.plain(g.text()).replaceAll("(?<=\\d)[ -](?=\\d)", "")).find());
    }

    /** Most of the payments they name must be on the account, and at least one. */
    private Boolean activityCorrect(Request r, AccountReader.Read read) {
        if (!r.answers().settled().contains(Ask.RECENT_ACTIVITY)) {
            return null;
        }
        OffsetDateTime since = r.run().cityNow().minus(RECENT);
        List<Entry> recent = read.ledger().newestFirst().stream().filter(e -> e.at().isAfter(since)).toList();
        int hits = 0;
        int misses = 0;
        for (Answers.Given given : r.answers().to(Ask.RECENT_ACTIVITY)) {
            for (AnswerReader.Payment payment : readings.activity(r.run(), r.ref().caseId(), given)) {
                boolean found = recent.stream().anyMatch(e -> e.amount() == payment.amount()
                        && (payment.direction().isEmpty() || payment.direction().equals("IN") == e.in()));
                hits += found ? 1 : 0;
                misses += found ? 0 : 1;
            }
        }
        return hits > 0 && hits >= misses;
    }

    /** What they say about the sender, compared with the sender in the records. Null until they answered. */
    private ReleaseCase.Source source(Request r, Held held, FreezeState freeze) {
        if (!r.answers().has(Ask.SOURCE_OF_MONEY)) {
            return null;
        }
        AnswerReader.Source said = readings.source(r.run(), r.ref().caseId(),
                r.answers().to(Ask.SOURCE_OF_MONEY).getLast());
        List<Entry> in = held.read().ledger().newestFirst().stream().filter(Entry::in).toList();
        List<Entry> frozen = in.stream().filter(e -> freeze.refs().contains(e.ref())).toList();
        if (frozen.isEmpty()) {
            frozen = in.stream().filter(e -> e.amount() == freeze.amount()).toList();
        }
        if (frozen.isEmpty()) {
            frozen = in.stream().filter(e -> e.amount() > freeze.amount()).limit(1).toList();
        }
        List<String> senders = frozen.stream().map(Entry::other).filter(s -> s != null).toList();
        boolean matches;
        if (!said.senderAccount().isEmpty()) {
            matches = senders.contains(said.senderAccount());
        } else if (!said.senderName().isEmpty()) {
            matches = senders.stream().anyMatch(s -> samePerson(said.senderName(), owner(r.run(), s)));
        } else {
            matches = said.explains();
        }
        return new ReleaseCase.Source(matches, said.amount());
    }

    private String owner(Run run, String account) {
        try {
            return city.account(run.runId(), account).owner();
        } catch (CityException e) {
            log.warn("run {}: account not read, {}", run.runKey(), e.code());
            return null;
        }
    }

    /** One shared name is enough, because people give nicknames. A record without a name contradicts nothing. */
    static boolean samePerson(String said, String record) {
        if (record == null) {
            return true;
        }
        Set<String> names = words(record);
        return words(said).stream().anyMatch(names::contains);
    }

    private static Set<String> words(String name) {
        Set<String> words = new LinkedHashSet<>(List.of(name.toLowerCase(Locale.ROOT).split("[^\\p{L}]+")));
        words.removeIf(w -> w.length() < 3 || NOT_A_NAME.matcher(w).matches());
        return words;
    }

    /** The account they named or the one the named payment went to, else their own accounts. */
    private Optional<Held> held(Request r, List<JsonNode> messages) {
        Set<String> candidates = new LinkedHashSet<>();
        r.reading().payments().forEach(p -> {
            candidates.add(p.toAccount());
            candidates.add(p.fromAccount());
        });
        messages.forEach(m -> candidates.addAll(MessageReader.accountsIn(m.path("text").asText())));
        Set<String> refs = new LinkedHashSet<>();
        messages.forEach(m -> refs.add(m.path("transfer_ref").asText("")));
        r.reading().payments().forEach(p -> refs.add(p.transactionId()));
        refs.stream().filter(ref -> !ref.isEmpty() && !ref.equals("null")).forEach(ref -> {
            try {
                candidates.add(city.transfer(r.run().runId(), ref).toAccount());
            } catch (CityException e) {
                log.warn("run {}: transfer not read, {}", r.run().runKey(), e.code());
            }
        });
        candidates.addAll(r.own());
        candidates.remove("");
        candidates.remove("CASH");
        Long claimed = TransferFinder.total(r.reading().payments());
        List<Held> all = new ArrayList<>();
        for (String account : candidates) {
            try {
                AccountReader.Read read = accounts.read(r.run().runId(), account, r.run().cityNow());
                read.freezes().stream().filter(f -> List.of("STARTING", "ACTIVE", "UNDER_REVIEW").contains(f.status()))
                        .forEach(f -> all.add(new Held(read, f)));
            } catch (CityException e) {
                log.warn("run {}: account not read, {}", r.run().runKey(), e.code());
            }
        }
        return all.stream().filter(h -> claimed != null && h.freeze().amount() == claimed).findFirst()
                .or(() -> all.stream().findFirst());
    }

    private void status(CaseRef ref, Decision decision) {
        db.sql("UPDATE cases SET status = ? WHERE run_key = ? AND id = ?")
                .params(decision.action() == Decision.Action.RELEASE ? "ACTING" : "WAITING", ref.runKey(), ref.caseId())
                .update();
    }

    private static List<String> releaseEvidence(List<Action> sent) {
        List<String> evidence = new ArrayList<>();
        sent.stream().filter(a -> a.type() == ActionType.RELEASE_FREEZE && a.state() == Action.State.DONE)
                .forEach(a -> a.request().path("evidence").forEach(e -> evidence.add(e.asText())));
        return evidence;
    }

    private static Plan close(String outcome, String toCaller, String toBank, List<String> evidence) {
        return new Plan(List.of(), List.of(), Optional.of(new Plan.Closing(outcome, toCaller, toBank, evidence)));
    }
}
