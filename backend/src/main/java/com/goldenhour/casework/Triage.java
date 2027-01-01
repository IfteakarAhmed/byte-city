package com.goldenhour.casework;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.CityClient;
import com.goldenhour.city.CityData;
import com.goldenhour.city.CityException;
import com.goldenhour.city.ErrorCode;
import com.goldenhour.engine.CaseRef;
import com.goldenhour.engine.Cases;
import com.goldenhour.engine.DirectReplies;
import com.goldenhour.engine.MessageIntake;
import com.goldenhour.engine.Run;
import com.goldenhour.engine.Runs;
import com.goldenhour.explain.CallerWords;
import com.goldenhour.explain.Language;
import com.goldenhour.trace.Theft;
import com.goldenhour.understand.Answerer;
import com.goldenhour.understand.LlmContext;
import com.goldenhour.understand.MessageReader;
import com.goldenhour.understand.MessageReading;
import com.goldenhour.understand.Names;
import com.goldenhour.understand.MessageReading.Kind;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Case or reply? A theft, a release request or a loss to look into gets a case; a question, spam or a court order
 * gets one reply. Reports of the same theft share a case.
 */
@Component
class Triage implements MessageIntake {
    private static final Logger log = LoggerFactory.getLogger(Triage.class);
    private static final Duration SAME_THEFT = Duration.ofHours(12);

    private final Runs runs;
    private final Cases cases;
    private final CaseStore store;
    private final Readings readings;
    private final TransferFinder finder;
    private final CityClient city;
    private final Answerer answerer;
    private final DirectReplies replies;
    private final JdbcClient db;
    private final TransactionTemplate tx;

    Triage(Runs runs, Cases cases, CaseStore store, Readings readings, TransferFinder finder, CityClient city,
           Answerer answerer, DirectReplies replies, JdbcClient db, TransactionTemplate tx) {
        this.runs = runs;
        this.cases = cases;
        this.store = store;
        this.readings = readings;
        this.finder = finder;
        this.city = city;
        this.answerer = answerer;
        this.replies = replies;
        this.db = db;
        this.tx = tx;
    }

    private record Message(Run run, String id, String bank, String customer, Set<String> own, String text,
                           OffsetDateTime at, String transferRef, MessageReading reading) {
        Language language() {
            return reading.language();
        }
    }

    @Override
    public Optional<CaseRef> receive(String runKey, JsonNode event) {
        String id = event.path("id").asText();
        Optional<CaseRef> known = cases.byMessage(runKey, id);
        if (known.isPresent()) {
            return known;
        }
        Run run = runs.get(runKey);
        if (run.ended() || replies.resend(run, id)) {
            return Optional.empty();
        }
        Message message = message(run, event);
        Optional<CaseRef> ref = route(message);
        ref.ifPresent(found -> db.sql("UPDATE llm_calls SET case_id = ? WHERE run_key = ? AND message_id = ?")
                .params(found.caseId(), runKey, id).update());
        return ref;
    }

    private Message message(Run run, JsonNode event) {
        Set<String> own = new LinkedHashSet<>();
        event.path("customer").path("accounts").forEach(a -> own.add(a.asText()));
        String transferRef = event.path("transfer_ref").asText("");
        return new Message(run, event.path("id").asText(), event.path("bank").asText(),
                event.path("customer").path("id").asText(), own, event.path("text").asText(),
                OffsetDateTime.parse(event.path("at").asText()), transferRef.equals("null") ? "" : transferRef,
                readings.message(run, event));
    }

    private Optional<CaseRef> route(Message m) {
        Kind kind = m.reading().kind();
        // A transfer chosen in the app is a payment to look into, whatever the words around it.
        if (!m.transferRef().isEmpty()
                && (kind == Kind.GENERAL_QUESTION || kind == Kind.ACCOUNT_QUESTION || kind == Kind.SPAM)) {
            kind = Kind.UNCLEAR;
        }
        log.info("run {} message {}: {}", m.run().runKey(), m.id(), kind);
        return switch (kind) {
            case COURT_ORDER -> reply(m, CallerWords.courtOrder(m.language()));
            case SPAM -> reply(m, CallerWords.spam(m.language()));
            case GENERAL_QUESTION -> reply(m, answer(m));
            case ACCOUNT_QUESTION -> reply(m, aboutAccount(m));
            case RELEASE_REQUEST -> Optional.of(releaseCase(m));
            case THEFT, MISTAKEN_TRANSFER, DISPUTE, UNCLEAR -> loss(m, kind);
        };
    }

    private Optional<CaseRef> reply(Message m, String text) {
        replies.send(m.run(), m.id(), text);
        return Optional.empty();
    }

    private String answer(Message m) {
        return answerer.answer(m.bank(), m.text(), m.reading().documentIds(), m.language(), m.at().toLocalDate(),
                        new LlmContext(m.run().runKey(), null, m.id()))
                .orElseGet(() -> CallerWords.noAnswer(m.language()));
    }

    /** City Notice 2: only the owner hears about an account. */
    private String aboutAccount(Message m) {
        List<String> named = MessageReader.accountsIn(m.text());
        boolean others = named.stream().anyMatch(a -> !m.own().contains(a))
                || named.isEmpty() && m.reading().aboutSomeoneElse();
        if (others || m.own().isEmpty()) {
            return CallerWords.ownerOnly(m.language());
        }
        List<String> lines = new ArrayList<>();
        for (String account : named.isEmpty() ? m.own() : named) {
            try {
                CityData.Account found = city.account(m.run().runId(), account);
                if (found.balance() != null) {
                    long held = found.visibleFreezes().stream().filter(f -> "ACTIVE".equals(f.status())
                            || "UNDER_REVIEW".equals(f.status())).mapToLong(CityData.Freeze::amount).sum();
                    lines.add(CallerWords.balance(m.language(), account, found.balance(), held));
                }
            } catch (CityException e) {
                log.warn("run {}: account not read, {}", m.run().runKey(), e.code());
            }
        }
        return lines.isEmpty() ? CallerWords.noBalance(m.language()) : String.join(" ", lines);
    }

    private CaseRef releaseCase(Message m) {
        return tx.execute(status -> {
            CaseRef ref = cases.forMessage(m.run().runKey(), m.id());
            store.setType(ref, "RELEASE");
            return ref;
        });
    }

    private Optional<CaseRef> loss(Message m, Kind kind) {
        Set<String> mentioned = new LinkedHashSet<>();
        if (!m.transferRef().isEmpty()) {
            mentioned.add(m.transferRef());
        }
        m.reading().payments().stream().map(MessageReading.Payment::transactionId).filter(id -> !id.isEmpty())
                .forEach(mentioned::add);
        List<CaseStore.SavedTheft> found = lookUp(m.run(), mentioned);
        boolean received = found.stream().anyMatch(t -> m.own().contains(t.theft().toAccount()));
        boolean sent = found.stream().anyMatch(t -> m.own().contains(t.theft().fromAccount()));
        // Someone who received the payment does not report a theft. They ask about their money.
        if (received && !sent && kind != Kind.MISTAKEN_TRANSFER) {
            return Optional.of(releaseCase(m));
        }
        CaseReader.Reading reading = new CaseReader.Reading(null,
                CaseReader.claim(m.reading().payments(), m.at()), m.reading().payments(), m.language(), List.of(),
                m.reading().severalPayments());
        String from = reading.claim().fromAccount();
        if (found.isEmpty()) {
            found = lookUp(m.run(), finder.find(m.run(), from != null ? List.of(from) : m.own(), reading.claim(),
                    m.at()));
        }
        boolean named = !mentioned.isEmpty() || !m.reading().payments().isEmpty();
        if (!named && kind != Kind.THEFT) {
            return reply(m, switch (kind) {
                case MISTAKEN_TRANSFER -> CallerWords.mistaken(m.language());
                case DISPUTE -> CallerWords.dispute(m.language());
                default -> CallerWords.moreDetails(m.language());
            });
        }
        if (found.isEmpty() && from == null && m.reading().aboutSomeoneElse()) {
            from = victimNamed(m);
        }
        return Optional.of(theftCase(m, mentioned, found, from, named));
    }

    /**
     * A relative names the person, not the account: the open case of tonight whose account holder they name. A name
     * that is only alike, as when it was written in Bangla, counts when it fits exactly one of these accounts.
     */
    private String victimNamed(Message m) {
        String text = spaced(m.text());
        List<String> victims = db.sql("""
                        SELECT t.from_account FROM case_thefts t JOIN cases c ON c.id = t.case_id
                        WHERE t.run_key = ? AND c.type = 'THEFT' AND c.closed_at IS NULL AND t.at BETWEEN ? AND ?
                        GROUP BY t.from_account ORDER BY min(c.id)""")
                .params(m.run().runKey(), m.at().minus(SAME_THEFT), m.at().plus(SAME_THEFT)).query(String.class).list();
        List<String> alike = new ArrayList<>();
        for (String account : victims) {
            try {
                String owner = city.account(m.run().runId(), account).owner();
                if (owner != null && owner.strip().contains(" ") && text.contains(spaced(owner))) {
                    return account;
                }
                if (Names.alike(m.reading().personName(), owner)) {
                    alike.add(account);
                }
            } catch (CityException e) {
                log.warn("run {}: account not read, {}", m.run().runKey(), e.code());
            }
        }
        return alike.size() == 1 ? alike.getFirst() : null;
    }

    /** Lower case with single spaces and one around the whole, so that only whole names are found. */
    private static String spaced(String text) {
        return " " + text.toLowerCase().replaceAll("[^\\p{L}\\p{M}\\p{N}]+", " ").strip() + " ";
    }

    private List<CaseStore.SavedTheft> lookUp(Run run, Iterable<String> refs) {
        List<CaseStore.SavedTheft> found = new ArrayList<>();
        for (String ref : refs) {
            try {
                CityData.Transfer t = city.transfer(run.runId(), ref);
                found.add(new CaseStore.SavedTheft(new Theft(t.ref(), t.at(), t.amount(), t.fromAccount(),
                        t.toAccount(), t.toBank()), t.fromBank()));
            } catch (CityException e) {
                if (e.code() != ErrorCode.TRANSFER_NOT_FOUND) {
                    throw e;
                }
            }
        }
        return found;
    }

    /** One transaction, one theft: reports that arrive together must not each open a case. */
    private CaseRef theftCase(Message m, Set<String> mentioned, List<CaseStore.SavedTheft> found, String claimedFrom,
                              boolean named) {
        String runKey = m.run().runKey();
        return tx.execute(status -> {
            db.sql("SELECT pg_advisory_xact_lock(hashtext(?))::text").param(runKey + "|triage")
                    .query(String.class).single();
            Optional<CaseRef> same = sameTheft(m, mentioned, found, claimedFrom, named);
            CaseRef ref = same.orElseGet(() -> cases.forMessage(runKey, m.id()));
            same.ifPresent(open -> cases.join(open, m.id()));
            store.setType(ref, "THEFT");
            if (!found.isEmpty()) {
                String victim = "account:" + found.getFirst().theft().fromAccount();
                store.saveNewThefts(ref, found, victim);
            }
            return ref;
        });
    }

    /**
     * An open case with the same transfer; or with the same victim account and the same night's theft; or, for a
     * caller who names no payment at all, their own open case. Never joined on the account that received money.
     */
    private Optional<CaseRef> sameTheft(Message m, Set<String> mentioned, List<CaseStore.SavedTheft> found,
                                        String claimedFrom, boolean named) {
        String runKey = m.run().runKey();
        Set<String> refs = new LinkedHashSet<>(mentioned);
        found.forEach(t -> refs.add(t.theft().ref()));
        for (String transferRef : refs) {
            List<Boolean> closed = db.sql("""
                            SELECT c.closed_at IS NOT NULL FROM case_thefts t JOIN cases c ON c.id = t.case_id
                            WHERE t.run_key = ? AND t.ref = ? AND c.type = 'THEFT' ORDER BY 1, c.id""")
                    .params(runKey, transferRef).query(Boolean.class).list();
            if (!closed.isEmpty()) {
                // A report of a transfer whose case is closed gets its own case, which ends as a duplicate.
                return closed.getFirst() ? Optional.empty() : db.sql("""
                                SELECT c.id FROM case_thefts t JOIN cases c ON c.id = t.case_id
                                WHERE t.run_key = ? AND t.ref = ? AND c.type = 'THEFT' AND c.closed_at IS NULL
                                ORDER BY c.id LIMIT 1""")
                        .params(runKey, transferRef).query(Long.class).optional()
                        .map(id -> new CaseRef(runKey, id));
            }
        }
        Set<String> victims = new LinkedHashSet<>();
        found.forEach(t -> victims.add(t.theft().fromAccount()));
        if (claimedFrom != null) {
            victims.add(claimedFrom);
        }
        // Without a transfer of its own, a message from the owner speaks of the theft from their account.
        if (victims.isEmpty() && found.isEmpty()) {
            victims.addAll(m.own());
        }
        OffsetDateTime at = found.isEmpty() ? m.at() : found.getFirst().theft().at();
        for (String victim : victims) {
            Optional<Long> open = db.sql("""
                            SELECT c.id FROM case_thefts t JOIN cases c ON c.id = t.case_id
                            WHERE t.run_key = ? AND t.from_account = ? AND c.type = 'THEFT' AND c.closed_at IS NULL
                              AND t.at BETWEEN ? AND ? ORDER BY c.id LIMIT 1""")
                    .params(runKey, victim, at.minus(SAME_THEFT), at.plus(SAME_THEFT)).query(Long.class).optional();
            if (open.isPresent()) {
                return open.map(id -> new CaseRef(runKey, id));
            }
        }
        if (named || m.customer().isEmpty()) {
            return Optional.empty();
        }
        return db.sql("""
                        SELECT c.id FROM cases c JOIN case_messages cm ON cm.case_id = c.id
                        JOIN inbox_events e ON e.run_key = cm.run_key AND e.kind = 'MESSAGE' AND e.payload ->> 'id' = cm.message_id
                        WHERE c.run_key = ? AND c.type = 'THEFT' AND c.closed_at IS NULL
                          AND e.payload -> 'customer' ->> 'id' = ? ORDER BY c.id LIMIT 1""")
                .params(runKey, m.customer()).query(Long.class).optional().map(id -> new CaseRef(runKey, id));
    }
}
