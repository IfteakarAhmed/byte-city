package com.goldenhour.casework;

import static java.util.stream.Collectors.toMap;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.ActionType;
import com.goldenhour.city.CityClient;
import com.goldenhour.city.CityData;
import com.goldenhour.city.CityException;
import com.goldenhour.city.ErrorCode;
import com.goldenhour.decide.Ask;
import com.goldenhour.decide.FreezeState;
import com.goldenhour.decide.Holder;
import com.goldenhour.decide.OtherReport;
import com.goldenhour.decide.Outcome;
import com.goldenhour.decide.TheftCase;
import com.goldenhour.decide.TheftDecider;
import com.goldenhour.engine.Action;
import com.goldenhour.engine.ActionLog;
import com.goldenhour.engine.CaseRef;
import com.goldenhour.engine.Run;
import com.goldenhour.rules.Evidence;
import com.goldenhour.rules.EvidenceKind;
import com.goldenhour.rules.RuleBook;
import com.goldenhour.trace.Ledger;
import com.goldenhour.trace.Theft;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Collects what is saved and what the city shows, and follows the money until no account is left to read. */
@Component
class FactLoader {
    private static final Logger log = LoggerFactory.getLogger(FactLoader.class);

    private final CityClient city;
    private final AccountReader accounts;
    private final CaseReader reader;
    private final CaseStore store;
    private final ActionLog actions;
    private final RuleBooks books;
    private final TheftDecider decider;

    FactLoader(CityClient city, AccountReader accounts, CaseReader reader, CaseStore store, ActionLog actions,
               RuleBooks books, TheftDecider decider) {
        this.city = city;
        this.accounts = accounts;
        this.reader = reader;
        this.store = store;
        this.actions = actions;
        this.books = books;
        this.decider = decider;
    }

    /** What the caller's answers amount to. */
    private record Answers(Set<Ask> settled, Set<Ask> given, List<Evidence> evidence) {
    }

    /** Empty when this is not a theft report that we can handle yet. */
    Optional<Facts> load(Run run, CaseRef ref) {
        List<JsonNode> messages = store.messages(ref);
        List<Action> sent = actions.ofCase(ref);
        Answers answers = answers(ref, sent);
        var reading = reader.read(messages, answers.given().contains(Ask.HOW_IT_HAPPENED));
        if (reading.isEmpty()) {
            return Optional.empty();
        }
        JsonNode customer = messages.getFirst().path("customer");
        Set<String> own = new HashSet<>();
        customer.path("accounts").forEach(a -> own.add(a.asText()));
        List<CaseStore.SavedTheft> thefts = thefts(run, ref, reading.get().transferRefs());
        // Someone who received the payment does not report a theft. Most likely they ask for a release.
        if (thefts.stream().anyMatch(t -> own.contains(t.theft().toAccount()) && !own.contains(t.theft().fromAccount()))) {
            return Optional.empty();
        }

        RuleBook book = books.of(run.runKey());
        Set<String> toRead = new LinkedHashSet<>();
        thefts.forEach(t -> toRead.addAll(List.of(t.theft().fromAccount(), t.theft().toAccount())));
        store.freezes(ref).forEach(row -> toRead.add(row.accountId()));
        toRead.remove("CASH");
        OffsetDateTime since = thefts.stream().map(t -> t.theft().at()).min(Comparator.naturalOrder())
                .orElse(run.cityNow());

        Map<String, AccountReader.Read> read = new LinkedHashMap<>();
        Set<String> unreachable = new LinkedHashSet<>();
        while (true) {
            toRead.forEach(account -> readAccount(run, account, since, read, unreachable));
            List<OwnFreeze> freezes = ownFreezes(ref, sent, read, book);
            TheftCase theft = theftCase(run, ref, reading.get(), customer.path("id").asText(), own, thefts, read, freezes,
                    sent, answers.evidence());
            Outcome outcome = decider.decide(theft, book);
            toRead.clear();
            outcome.toLookUp().stream().filter(a -> !read.containsKey(a) && !unreachable.contains(a)).forEach(toRead::add);
            if (toRead.isEmpty()) {
                store.saveThefts(ref, thefts, theft.victimId());
                Map<String, String> owners = new HashMap<>();
                read.forEach((id, r) -> {
                    if (r.owner() != null) {
                        owners.put(id, r.owner());
                    }
                });
                return Optional.of(new Facts(theft, outcome, book, sent, freezes, answers.settled(), unreachable,
                        books.unread(run.runKey()), store.duplicateOf(ref), messages.getFirst().path("id").asText(),
                        run.endsAt(), owners));
            }
        }
    }

    /** One bank that does not answer must not stop the work at the others. */
    private void readAccount(Run run, String account, OffsetDateTime since, Map<String, AccountReader.Read> read,
                             Set<String> unreachable) {
        try {
            read.put(account, accounts.read(run.runId(), account, since));
        } catch (CityException e) {
            log.warn("run {}: account not read, {}", run.runKey(), e.code());
            unreachable.add(account);
        }
    }

    private List<CaseStore.SavedTheft> thefts(Run run, CaseRef ref, List<String> transferRefs) {
        Map<String, CaseStore.SavedTheft> saved = store.thefts(ref).stream()
                .collect(toMap(t -> t.theft().ref(), t -> t));
        List<CaseStore.SavedTheft> thefts = new ArrayList<>();
        for (String transferRef : transferRefs) {
            if (saved.containsKey(transferRef)) {
                thefts.add(saved.get(transferRef));
                continue;
            }
            try {
                CityData.Transfer t = city.transfer(run.runId(), transferRef);
                thefts.add(new CaseStore.SavedTheft(new Theft(t.ref(), t.at(), t.amount(), t.fromAccount(),
                        t.toAccount(), t.toBank()), t.fromBank()));
            } catch (CityException e) {
                if (e.code() != ErrorCode.TRANSFER_NOT_FOUND) {
                    throw e;
                }
            }
        }
        return thefts;
    }

    private TheftCase theftCase(Run run, CaseRef ref, CaseReader.Reading reading, String customerId, Set<String> own,
                                List<CaseStore.SavedTheft> thefts, Map<String, AccountReader.Read> read,
                                List<OwnFreeze> freezes, List<Action> sent, List<Evidence> evidence) {
        String victim = thefts.isEmpty() ? null : thefts.getFirst().theft().fromAccount();
        String owner = victim == null || !read.containsKey(victim) ? null : read.get(victim).holder().customerId();
        boolean ownerConfirmed = own.contains(victim) || customerId.equals(owner);
        String victimId = ownerConfirmed ? customerId : owner != null ? owner : "account:" + victim;

        List<FreezeState> states = new ArrayList<>(freezes.stream().map(OwnFreeze::state).toList());
        states.addAll(otherFreezes(run, ref, freezes, read));
        Map<String, Ledger> ledgers = new HashMap<>();
        Map<String, Holder> holders = new HashMap<>();
        read.forEach((id, r) -> {
            ledgers.put(id, r.ledger());
            holders.put(id, withSamePhone(r, read));
        });
        List<OtherReport> reports = store.otherReports(ref);
        return new TheftCase(victimId, ownerConfirmed, reading.story(), reading.claim(),
                thefts.stream().map(CaseStore.SavedTheft::theft).toList(), ledgers, holders, states, reports,
                evidence, read.entrySet().stream().filter(e -> e.getValue().university()).map(Map.Entry::getKey)
                .collect(Collectors.toSet()), run.cityNow());
    }

    private static Holder withSamePhone(AccountReader.Read read, Map<String, AccountReader.Read> all) {
        Holder h = read.holder();
        Set<String> same = read.phone() == null ? Set.of() : all.values().stream()
                .filter(o -> read.phone().equals(o.phone())).map(o -> o.holder().accountId())
                .filter(id -> !id.equals(h.accountId())).collect(Collectors.toSet());
        return new Holder(h.accountId(), h.bank(), h.type(), h.customerId(), h.opened(), h.months(), h.simChangedAt(), same);
    }

    /** Saved freezes as the city shows them now, and requests that the bank has not answered. */
    private List<OwnFreeze> ownFreezes(CaseRef ref, List<Action> sent, Map<String, AccountReader.Read> read,
                                       RuleBook book) {
        List<OwnFreeze> all = new ArrayList<>();
        for (CaseStore.FreezeRow row : store.freezes(ref)) {
            CityData.Freeze live = read.values().stream().flatMap(r -> r.freezes().stream())
                    .filter(f -> f.freezeId().equals(row.freezeId())).findFirst().orElse(null);
            CaseStore.FreezeRow now = live == null ? row : store.sync(ref, row, live);
            OffsetDateTime endsAt = now.temporary() ? store.endsAt(ref, now, books.temporaryMinutes(book, now.basis())) : null;
            all.add(new OwnFreeze(now.state(true), bankOf(now.accountId(), read), endsAt));
        }
        sent.stream().filter(a -> a.type() == ActionType.REQUEST_FREEZE && a.open() && !a.intentKey().startsWith("RENEW:"))
                .forEach(a -> {
                    String account = a.request().path("account_id").asText();
                    all.add(new OwnFreeze(new FreezeState(null, account, a.request().path("amount").asLong(),
                            FreezeState.Status.REQUESTED, false, a.request().path("basis").asText(), true, Set.of(), null,
                            null), bankOf(account, read), null));
                });
        return all;
    }

    private static String bankOf(String account, Map<String, AccountReader.Read> read) {
        return read.containsKey(account) ? read.get(account).holder().bank() : null;
    }

    /** Freezes of other cases and earlier shifts. A freeze the bank made from our open request is counted there. */
    private List<FreezeState> otherFreezes(Run run, CaseRef ref, List<OwnFreeze> own, Map<String, AccountReader.Read> read) {
        Set<String> ours = own.stream().map(o -> o.state().freezeId()).filter(id -> id != null).collect(Collectors.toSet());
        Map<String, CaseStore.FreezeRow> known = store.freezesOfRun(ref).stream()
                .collect(toMap(CaseStore.FreezeRow::freezeId, r -> r));
        return read.values().stream().flatMap(r -> r.freezes().stream())
                .filter(f -> !ours.contains(f.freezeId()))
                .filter(f -> known.containsKey(f.freezeId()) || own.stream().noneMatch(o -> o.state().freezeId() == null
                        && o.state().accountId().equals(f.accountId()) && o.state().amount() == f.amount()))
                .map(f -> {
                    CaseStore.FreezeRow row = known.get(f.freezeId());
                    return new FreezeState(f.freezeId(), f.accountId(), f.amount(),
                            FreezeState.Status.valueOf(f.status()), "TEMPORARY".equals(f.kind()), f.basis(), false,
                            row == null ? Set.of() : row.refs(), row == null ? null : row.frozenAt(),
                            row == null ? null : row.endedAt());
                }).toList();
    }

    private Answers answers(CaseRef ref, List<Action> sent) {
        Set<Ask> settled = EnumSet.noneOf(Ask.class);
        Set<Ask> given = EnumSet.noneOf(Ask.class);
        List<Evidence> evidence = new ArrayList<>();
        List<JsonNode> reports = new ArrayList<>();
        for (Action a : sent) {
            if (a.type() == ActionType.ASK_CALLER && a.finished()) {
                Ask info = Ask.valueOf(a.request().path("info").asText());
                String status = a.result() == null ? "NONE" : a.result().path("status").asText("NONE");
                if (!status.equals("LATER")) {
                    settled.add(info);
                }
                if (status.equals("AVAILABLE")) {
                    accept(info, a.result(), given, evidence, reports);
                }
            } else if (a.type() == ActionType.ESCALATE && a.state() == Action.State.DONE) {
                evidence.add(new Evidence(a.result().path("evidence_id").asText(), EvidenceKind.APPROVAL,
                        a.request().path("account_id").asText(), a.request().path("amount").asLong()));
            }
        }
        for (JsonNode update : store.callerUpdates(ref)) {
            Ask info = Ask.valueOf(update.path("info").asText());
            settled.add(info);
            accept(info, update, given, evidence, reports);
        }
        // A police report is evidence only after it was read and agreed with the bank records.
        Set<String> matching = store.matchingFiles(ref.runKey());
        reports.forEach(answer -> answer.path("attachments").forEach(file -> {
            if (matching.contains(file.path("id").asText())) {
                evidence.add(Evidence.of(file.path("id").asText(), EvidenceKind.POLICE_REPORT, null));
            }
        }));
        return new Answers(settled, given, evidence);
    }

    private static void accept(Ask info, JsonNode answer, Set<Ask> given, List<Evidence> evidence, List<JsonNode> reports) {
        given.add(info);
        evidence.add(Evidence.of(answer.path("evidence_id").asText(), EvidenceKind.STATEMENT, null));
        if (info == Ask.POLICE_REPORT) {
            reports.add(answer);
        }
    }
}
