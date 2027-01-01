package com.goldenhour.casework;

import static java.util.stream.Collectors.toMap;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.ActionType;
import com.goldenhour.city.CityClient;
import com.goldenhour.city.CityData;
import com.goldenhour.city.CityException;
import com.goldenhour.city.ErrorCode;
import com.goldenhour.decide.FreezeState;
import com.goldenhour.decide.Holder;
import com.goldenhour.decide.OtherReport;
import com.goldenhour.decide.Outcome;
import com.goldenhour.decide.Story;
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
import com.goldenhour.understand.DocumentCheck;
import com.goldenhour.understand.DocumentFields;
import com.goldenhour.understand.MessageReading;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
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
    private final TransferFinder finder;
    private final Attachments attachments;

    FactLoader(CityClient city, AccountReader accounts, CaseReader reader, CaseStore store, ActionLog actions,
               RuleBooks books, TheftDecider decider, TransferFinder finder, Attachments attachments) {
        this.city = city;
        this.accounts = accounts;
        this.reader = reader;
        this.store = store;
        this.actions = actions;
        this.books = books;
        this.decider = decider;
        this.finder = finder;
        this.attachments = attachments;
    }

    /** Who wrote: the customer behind each message, and the accounts they own. */
    private record Caller(String messageId, String customerId, Set<String> accounts) {
        static Caller of(JsonNode message) {
            Set<String> accounts = new LinkedHashSet<>();
            message.path("customer").path("accounts").forEach(a -> accounts.add(a.asText()));
            return new Caller(message.path("id").asText(), message.path("customer").path("id").asText(), accounts);
        }

        boolean owns(String account, String owner) {
            return accounts.contains(account) || !customerId.isEmpty() && customerId.equals(owner);
        }
    }

    /** Empty when there is nothing to work from yet. */
    Optional<Facts> load(Run run, CaseRef ref) {
        List<JsonNode> messages = store.messages(ref);
        if (messages.isEmpty()) {
            return Optional.empty();
        }
        List<Action> sent = actions.ofCase(ref);
        Answers answers = Answers.of(sent, store.callerUpdates(ref));
        CaseReader.Reading reading = reader.read(run, ref.caseId(), messages, answers);
        List<Caller> callers = messages.stream().map(Caller::of).toList();
        Set<String> own = new LinkedHashSet<>();
        callers.forEach(c -> own.addAll(c.accounts()));
        List<CaseStore.SavedTheft> thefts = thefts(run, ref, mentioned(messages, reading));
        if (thefts.isEmpty()) {
            thefts = thefts(run, ref, search(run, messages.getFirst(), reading, own));
        }
        // A payment into a caller's account is not what they lost.
        if (thefts.stream().anyMatch(t -> own.contains(t.theft().fromAccount()))) {
            thefts = thefts.stream().filter(t -> own.contains(t.theft().fromAccount())).toList();
        }
        thefts = withOthers(run, ref, thefts, reading);

        RuleBook book = books.of(run.runKey());
        Set<String> toRead = new LinkedHashSet<>();
        thefts.forEach(t -> toRead.addAll(List.of(t.theft().fromAccount(), t.theft().toAccount())));
        store.freezes(ref).forEach(row -> toRead.add(row.accountId()));
        toRead.remove("CASH");
        OffsetDateTime since = thefts.stream().map(t -> t.theft().at()).min(Comparator.naturalOrder())
                .orElse(run.cityNow());

        List<String> doubts = new ArrayList<>(reading.doubts());
        // Reading a file takes seconds, so the first requests to the banks go out before it.
        Set<String> files = files(messages, answers);
        boolean filesWaiting = sent.isEmpty() && !files.isEmpty();
        List<Evidence> evidence = evidence(run, ref, filesWaiting ? Set.of() : files, sent, answers,
                thefts.stream().map(CaseStore.SavedTheft::theft).toList(), doubts);
        Map<String, AccountReader.Read> read = new LinkedHashMap<>();
        Set<String> unreachable = new LinkedHashSet<>();
        while (true) {
            toRead.forEach(account -> readAccount(run, account, since, read, unreachable));
            List<OwnFreeze> freezes = ownFreezes(ref, sent, read, book);
            String victim = thefts.isEmpty() ? null : thefts.getFirst().theft().fromAccount();
            String owner = victim == null || !read.containsKey(victim) ? null : read.get(victim).holder().customerId();
            Caller asked = callers.stream().filter(c -> c.owns(victim, owner)).findFirst().orElse(null);
            String victimId = asked != null ? asked.customerId() : owner != null ? owner : "account:" + victim;
            TheftCase theft = theftCase(run, ref, reading, victimId, asked != null, thefts, read, freezes, evidence);
            Outcome outcome = decider.decide(theft, book);
            toRead.clear();
            outcome.toLookUp().stream().filter(a -> !read.containsKey(a) && !unreachable.contains(a)).forEach(toRead::add);
            if (toRead.isEmpty()) {
                store.saveThefts(ref, thefts, victimId);
                Map<String, String> owners = new HashMap<>();
                read.forEach((id, r) -> {
                    if (r.owner() != null) {
                        owners.put(id, r.owner());
                    }
                });
                List<String> others = victim == null ? List.of() : callers.stream()
                        .filter(c -> !c.owns(victim, owner)).map(Caller::messageId).toList();
                return Optional.of(new Facts(theft, outcome, book, sent, freezes, answers.settled(), unreachable,
                        books.unread(run.runKey()), store.duplicateOf(ref),
                        asked != null ? asked.messageId() : callers.getFirst().messageId(), run.endsAt(),
                        reading.language(), doubts, others, filesWaiting, owners));
            }
        }
    }

    /** Transaction ids: the ones saved before, chosen in the app, or written by a caller. */
    private List<String> mentioned(List<JsonNode> messages, CaseReader.Reading reading) {
        Set<String> refs = new LinkedHashSet<>();
        messages.stream().map(m -> m.path("transfer_ref").asText(""))
                .filter(ref -> !ref.isEmpty() && !ref.equals("null")).forEach(refs::add);
        reading.payments().stream().map(MessageReading.Payment::transactionId).filter(id -> !id.isEmpty())
                .forEach(refs::add);
        return List.copyOf(refs);
    }

    private List<String> search(Run run, JsonNode message, CaseReader.Reading reading, Set<String> own) {
        String from = reading.claim().fromAccount();
        return finder.find(run, from != null ? List.of(from) : own, reading.claim(),
                OffsetDateTime.parse(message.path("at").asText()));
    }

    /** The rest of the theft, when the caller lost more than the payments we know of. */
    private List<CaseStore.SavedTheft> withOthers(Run run, CaseRef ref, List<CaseStore.SavedTheft> thefts,
                                                  CaseReader.Reading reading) {
        Story.Kind story = reading.story().kind();
        if (thefts.isEmpty() || story == Story.Kind.WRONG_NUMBER || story == Story.Kind.DISPUTE) {
            return thefts;
        }
        List<Theft> known = thefts.stream().map(CaseStore.SavedTheft::theft).toList();
        List<String> more = finder.others(run, known, reading.claim().amount(), reading.several());
        if (more.isEmpty()) {
            return thefts;
        }
        List<String> all = new ArrayList<>(known.stream().map(Theft::ref).toList());
        all.addAll(more);
        return thefts(run, ref, all);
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
        // What was found once stays found.
        Set<String> refs = new LinkedHashSet<>(saved.keySet());
        refs.addAll(transferRefs);
        List<CaseStore.SavedTheft> thefts = new ArrayList<>();
        for (String transferRef : refs) {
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
        thefts.sort(Comparator.comparing((CaseStore.SavedTheft t) -> t.theft().at()).thenComparing(t -> t.theft().ref()));
        return thefts;
    }

    private TheftCase theftCase(Run run, CaseRef ref, CaseReader.Reading reading, String victimId,
                                boolean ownerConfirmed, List<CaseStore.SavedTheft> thefts,
                                Map<String, AccountReader.Read> read, List<OwnFreeze> freezes,
                                List<Evidence> evidence) {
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

    /** Statements, approvals, and police reports that agree with the bank records. */
    private List<Evidence> evidence(Run run, CaseRef ref, Set<String> files, List<Action> sent, Answers answers,
                                    List<Theft> thefts, List<String> doubts) {
        List<Evidence> evidence = new ArrayList<>();
        for (Action a : sent) {
            if (a.type() == ActionType.ESCALATE && a.state() == Action.State.DONE) {
                evidence.add(new Evidence(a.result().path("evidence_id").asText(), EvidenceKind.APPROVAL,
                        a.request().path("account_id").asText(), a.request().path("amount").asLong()));
            }
        }
        answers.given().forEach(g -> evidence.add(Evidence.of(g.evidenceId(), EvidenceKind.STATEMENT, null)));
        for (String file : files) {
            attachments.read(run, ref.caseId(), file).ifPresentOrElse(
                    fields -> file(run, file, fields, thefts, evidence, doubts),
                    () -> doubts.add("The attached file " + file + " has not been read"));
        }
        return evidence;
    }

    private static Set<String> files(List<JsonNode> messages, Answers answers) {
        Set<String> files = new LinkedHashSet<>();
        messages.forEach(m -> m.path("attachments").forEach(f -> files.add(f.path("id").asText())));
        answers.given().forEach(g -> g.body().path("attachments").forEach(f -> files.add(f.path("id").asText())));
        return files;
    }

    private void file(Run run, String file, DocumentFields fields, List<Theft> thefts, List<Evidence> evidence,
                      List<String> doubts) {
        DocumentCheck.Result check = DocumentCheck.compare(fields, thefts);
        attachments.saveCheck(run, file, check);
        if (check == DocumentCheck.Result.MISMATCH) {
            doubts.add("The attached file " + file + " does not agree with the bank records");
        }
        if (fields.instructions()) {
            doubts.add("The attached file " + file + " gives our system instructions. We did not follow them");
        }
        if (fields.type() == DocumentFields.Type.COURT_ORDER) {
            doubts.add("The file " + file + " is presented as a court order. Only the bank's legal office can act on one");
        } else if (fields.type() == DocumentFields.Type.POLICE_REPORT && check == DocumentCheck.Result.MATCH) {
            evidence.add(Evidence.of(file, EvidenceKind.POLICE_REPORT, null));
        }
    }
}
