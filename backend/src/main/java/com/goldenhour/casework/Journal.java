package com.goldenhour.casework;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.goldenhour.city.ActionType;
import com.goldenhour.city.CityData;
import com.goldenhour.city.CityJson;
import com.goldenhour.decide.Decision;
import com.goldenhour.decide.Level;
import com.goldenhour.engine.Action;
import com.goldenhour.engine.ActionLog;
import com.goldenhour.engine.CaseRef;
import com.goldenhour.engine.Intent;
import com.goldenhour.explain.Words;
import com.goldenhour.trace.Place;
import com.goldenhour.trace.Theft;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** The case record that a bank officer reads. */
@Component
class Journal {
    private static final Set<ActionType> ACTING = EnumSet.of(ActionType.REQUEST_FREEZE, ActionType.CONFIRM_FREEZE,
            ActionType.RELEASE_FREEZE, ActionType.ESCALATE);

    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final ActionLog actions;
    private final CaseStore store;
    private final RuleBooks books;

    Journal(JdbcClient db, TransactionTemplate tx, ActionLog actions, CaseStore store, RuleBooks books) {
        this.db = db;
        this.tx = tx;
        this.actions = actions;
        this.store = store;
        this.books = books;
    }

    // Decisions

    private record Last(long id, String action, Long amount, String level, int score, String documentId, String title) {
    }

    /** A decision is written when it differs from the last one about the same account. */
    void decisions(CaseRef ref, Facts f, List<Decision> decisions) {
        for (Decision d : decisions) {
            String bank = d.accountId() == null ? null : bank(f, d.accountId());
            tx.executeWithoutResult(status -> save(ref, f.now(), bank, d, f.doubts(), f.unreadRules()));
        }
    }

    void decision(CaseRef ref, OffsetDateTime now, String bank, Decision d, List<String> doubts) {
        tx.executeWithoutResult(status -> save(ref, now, bank, d, doubts, List.of()));
    }

    private void save(CaseRef ref, OffsetDateTime now, String bank, Decision d, List<String> doubts,
                      List<String> unreadRules) {
        String title = Report.title(d, bank);
        Last last = db.sql("""
                        SELECT d.id, d.action, d.amount, d.level, d.score, d.document_id, s.title
                        FROM decisions d JOIN case_steps s ON s.id = d.step_id
                        WHERE d.run_key = ? AND d.case_id = ? AND d.account_id IS NOT DISTINCT FROM ?
                        ORDER BY d.id DESC LIMIT 1""")
                .params(Arrays.asList(ref.runKey(), ref.caseId(), d.accountId())).query(Last.class).optional().orElse(null);
        List<String> unsure = new java.util.ArrayList<>(d.unsure());
        unsure.addAll(doubts);
        String docId = d.documentId() != null ? d.documentId() : last == null ? null : last.documentId();
        if (docId != null && unreadRules.contains(docId)) {
            unsure.add("Nobody has read " + docId + " yet, so we assume the limits of the rule it replaced");
        }
        if (last != null && same(last, d, title)) {
            db.sql("UPDATE decisions SET evidence = ?::jsonb, unsure = ?::jsonb WHERE id = ?")
                    .params(json(d.evidence()), json(unsure), last.id()).update();
            return;
        }
        long step = db.sql("""
                        INSERT INTO case_steps (run_key, case_id, at, kind, title, result, state)
                        VALUES (?, ?, ?, 'DECISION', ?, ?, 'DONE') RETURNING id""")
                .params(ref.runKey(), ref.caseId(), now, title, Report.reason(d)).query(Long.class).single();
        db.sql("""
                        INSERT INTO decisions (run_key, case_id, step_id, action, account_id, amount, level, score, signals,
                                               document_id, quote, evidence, unsure, decided_at, reason)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?::jsonb, ?::jsonb, ?, ?)""")
                .params(Arrays.asList(ref.runKey(), ref.caseId(), step, d.action().name(), d.accountId(), d.amount(),
                        d.level() == null ? null : d.level().name(), d.score(), json(d.signals()), d.documentId(), d.quote(),
                        json(d.evidence()), json(unsure), now, d.reason())).update();
    }

    private static boolean same(Last last, Decision d, String title) {
        boolean sameLevel = Objects.equals(last.level(), d.level() == null ? null : d.level().name());
        // After "freeze it" the next look always says "keep it". That is no news for the reader.
        boolean nowKept = d.action() == Decision.Action.KEEP
                && Set.of("FREEZE", "CONFIRM", "RENEW", "KEEP").contains(last.action());
        return sameLevel && (nowKept || last.title().equals(title) && last.score() == d.score()
                && Objects.equals(last.documentId(), d.documentId()));
    }

    private static String bank(Facts f, String account) {
        return f.outcome().trace().place(account).map(Place::bank)
                .or(() -> java.util.Optional.ofNullable(f.theft().holders().get(account)).map(h -> h.bank())).orElse(null);
    }

    // Accounts and status

    /** Saves who is who. Returns the other open cases that must hear about a newly suspected account. */
    Set<CaseRef> accounts(CaseRef ref, Facts f, List<Decision> decisions) {
        Map<String, String> roles = new LinkedHashMap<>();
        Map<String, String> levels = new HashMap<>();
        decisions.stream().filter(d -> d.accountId() != null && d.level() != null).forEach(d -> {
            roles.put(d.accountId(), d.level() == Level.LOW ? "BYSTANDER" : "SUSPECT");
            levels.put(d.accountId(), d.level().name());
        });
        f.theft().thefts().stream().map(Theft::fromAccount).forEach(a -> roles.put(a, "VICTIM"));
        Set<CaseRef> toWake = new LinkedHashSet<>();
        roles.forEach((account, role) -> {
            Place place = f.outcome().trace().place(account).orElse(null);
            var holder = f.theft().holders().get(account);
            String type = holder == null ? null : holder.type();
            String owner = f.owners().get(account);
            long received = place == null ? 0L : place.received();
            long held = place == null ? 0L : place.held();
            String level = role.equals("VICTIM") ? null : levels.get(account);
            String prevRole = db.sql("SELECT role FROM case_accounts WHERE run_key = ? AND case_id = ? AND account_id = ?")
                    .params(ref.runKey(), ref.caseId(), account).query(String.class).optional().orElse(null);
            db.sql("""
                            INSERT INTO case_accounts (run_key, case_id, account_id, role, bank, owner, account_type,
                                                       received, held, level)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                            ON CONFLICT (run_key, case_id, account_id) DO UPDATE SET
                                role = excluded.role,
                                bank = coalesce(excluded.bank, case_accounts.bank),
                                owner = coalesce(excluded.owner, case_accounts.owner),
                                account_type = coalesce(excluded.account_type, case_accounts.account_type),
                                received = excluded.received,
                                held = excluded.held,
                                level = excluded.level""")
                    .params(Arrays.asList(ref.runKey(), ref.caseId(), account, role, bank(f, account), owner, type,
                            received, held, level)).update();
            if ("SUSPECT".equals(role) && !"SUSPECT".equals(prevRole)) {
                toWake.addAll(otherCasesWith(ref, account));
            }
        });
        saveFlows(ref, f);
        return toWake;
    }

    /** Records the held account and caller relation for a release case so the portal can show and scope it. */
    void releaseAccount(CaseRef ref, AccountReader.Read read, CityData.Freeze freeze, Decision decision, boolean owner) {
        String account = freeze.accountId();
        String role = decision.level() == Level.LOW ? "BYSTANDER" : "SUSPECT";
        String level = decision.level() == null ? null : decision.level().name();
        db.sql("""
                        INSERT INTO case_accounts (run_key, case_id, account_id, role, bank, owner, account_type,
                                                   received, held, level)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT (run_key, case_id, account_id) DO UPDATE SET
                            role = excluded.role,
                            bank = coalesce(excluded.bank, case_accounts.bank),
                            owner = coalesce(excluded.owner, case_accounts.owner),
                            account_type = coalesce(excluded.account_type, case_accounts.account_type),
                            held = excluded.held,
                            level = excluded.level""")
                .params(Arrays.asList(ref.runKey(), ref.caseId(), account, role, read.holder().bank(), read.owner(),
                        read.holder().type(), freeze.amount(), freeze.amount(), level)).update();
        db.sql("UPDATE cases SET caller_relation = ? WHERE run_key = ? AND id = ?")
                .params(owner ? "OWNER" : "REPORTER", ref.runKey(), ref.caseId()).update();
    }

    private void saveFlows(CaseRef ref, Facts f) {
        var trace = f.outcome().trace();
        String relation = f.theft().thefts().isEmpty() ? "UNKNOWN" : f.theft().ownerConfirmed() ? "OWNER" : "REPORTER";
        db.sql("UPDATE cases SET cashed_out = ?, out_of_sight = ?, caller_relation = ? WHERE run_key = ? AND id = ?")
                .params(trace.cashedOut(), trace.outOfSight(), relation, ref.runKey(), ref.caseId()).update();
        db.sql("DELETE FROM case_flows WHERE run_key = ? AND case_id = ?").params(ref.runKey(), ref.caseId()).update();
        for (var flow : trace.flows()) {
            String to = flow.to() != null ? flow.to() : "CASH".equals(flow.toBank()) ? "CASH" : "UNKNOWN";
            db.sql("""
                            INSERT INTO case_flows (run_key, case_id, ref, from_account, to_account, to_bank, amount, at)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                            ON CONFLICT (run_key, case_id, ref, from_account, to_account)
                            DO UPDATE SET amount = excluded.amount, to_bank = excluded.to_bank, at = excluded.at""")
                    .params(Arrays.asList(ref.runKey(), ref.caseId(), flow.ref(), flow.from(), to, flow.toBank(),
                            flow.stolen(), flow.at())).update();
        }
    }

    private List<CaseRef> otherCasesWith(CaseRef ref, String account) {
        return db.sql("""
                        SELECT c.id FROM case_accounts a JOIN cases c ON c.id = a.case_id
                        WHERE a.run_key = ? AND a.account_id = ? AND a.case_id <> ? AND c.closed_at IS NULL""")
                .params(ref.runKey(), account, ref.caseId()).query(Long.class).list().stream()
                .map(id -> new CaseRef(ref.runKey(), id)).toList();
    }

    void status(CaseRef ref, Facts f, List<Intent> missing) {
        boolean acting = missing.stream().anyMatch(i -> ACTING.contains(i.action().type()))
                || f.actions().stream().anyMatch(a -> a.open() && ACTING.contains(a.type()));
        db.sql("UPDATE cases SET status = ? WHERE run_key = ? AND id = ?")
                .params(acting ? "ACTING" : "WAITING", ref.runKey(), ref.caseId()).update();
    }

    // The timeline. Written from saved rows, so a restart loses nothing and repeats nothing.

    private record Line(String key, OffsetDateTime at, String kind, String title, String result, String state) {
    }

    void record(CaseRef ref, OffsetDateTime now) {
        if (now == null) {
            return;
        }
        Map<String, String> banks = new HashMap<>();
        db.sql("SELECT account_id, bank FROM case_accounts WHERE run_key = ? AND case_id = ?")
                .params(ref.runKey(), ref.caseId()).query(rs -> {
                    banks.put(rs.getString(1), rs.getString(2));
                });
        List<JsonNode> messages = store.messages(ref);
        messages.forEach(m -> save(ref, new Line("MESSAGE:" + m.path("id").asText(), at(m), "MESSAGE",
                "A customer of " + Words.bank(m.path("bank").asText()) + " wrote to us", null, "DONE")));
        store.thefts(ref).forEach(t -> save(ref, new Line("LOOKUP:" + t.theft().ref(), at(messages.getFirst()), "LOOKUP",
                "Found the reported transfer in the bank records",
                Words.tk(t.theft().amount()) + " went from " + Words.accountAt(t.theft().fromAccount(), t.fromBank())
                        + " to " + Words.accountAt(t.theft().toAccount(), t.theft().toBank()), "DONE")));
        List<CaseStore.FreezeRow> freezes = store.freezes(ref);
        actions.ofCase(ref).forEach(a -> save(ref, line(a, banks, freezes, now)));
        store.callerUpdates(ref).forEach(u -> save(ref, new Line("UPDATE:" + u.path("n").asText(), at(u), "ANSWER",
                "The caller sent " + asked(u.path("info").asText()), null, "DONE")));
        seen(ref).forEach(e -> save(ref, seenLine(ref.runKey(), e, banks)));
        closing(ref);
    }

    private List<JsonNode> seen(CaseRef ref) {
        return db.sql("""
                        SELECT e.payload FROM inbox_events e WHERE e.run_key = :run AND (
                            e.kind = 'TRANSFER_SEEN' AND e.payload ->> 'action_id' IN
                                (SELECT action_id FROM actions WHERE run_key = :run AND case_id = :case)
                            OR e.kind = 'FREEZE_LAPSED' AND e.payload ->> 'freeze_id' IN
                                (SELECT freeze_id FROM freezes WHERE run_key = :run AND case_id = :case)
                            OR e.kind = 'RULE_CHANGE' AND EXISTS
                                (SELECT 1 FROM freezes f WHERE f.run_key = :run AND f.case_id = :case
                                 AND e.payload -> 'freezes_under_review' @> to_jsonb(f.freeze_id)))
                        ORDER BY e.n""")
                .param("run", ref.runKey()).param("case", ref.caseId()).query(String.class).list().stream()
                .map(CaseStore::tree).toList();
    }

    private Line seenLine(String runKey, JsonNode e, Map<String, String> banks) {
        String key = e.path("kind").asText() + ":" + e.path("n").asText();
        String account = e.path("account_id").asText();
        return switch (e.path("kind").asText()) {
            case "TRANSFER_SEEN" -> {
                JsonNode t = e.path("transfer");
                boolean in = t.path("dir").asText().equals("IN");
                String other = t.hasNonNull("other") ? Words.accountAt(t.path("other").asText(), t.path("other_bank").asText())
                        : t.path("other_bank").asText().equals("CASH") ? "cash" : "an account at " + Words.bank(t.path("other_bank").asText());
                yield new Line(key, at(e), "LOOKUP", "We saw money move while watching " + Words.accountAt(account, banks.get(account)),
                        Words.tk(t.path("amount").asLong()) + (in ? " came in from " : " went out to ") + other, "DONE");
            }
            case "FREEZE_LAPSED" -> new Line(key, at(e), "RESULT", "The temporary freeze in "
                    + Words.accountAt(account, banks.get(account)) + " ended",
                    Words.tk(e.path("amount").asLong()) + " is no longer held, because nobody confirmed it in time", "FAILED");
            default -> new Line(key, at(e), "RULE_CHANGE", Words.bank(e.path("bank").asText()) + " replaced "
                    + e.path("withdrawn").asText() + " with " + e.path("document").path("id").asText(),
                    books.describeChange(runKey, e.path("withdrawn").asText()), "DONE");
        };
    }

    private static Line line(Action a, Map<String, String> banks, List<CaseStore.FreezeRow> freezes, OffsetDateTime now) {
        OffsetDateTime at = a.citySentAt() != null ? a.citySentAt() : now;
        String kind = a.type() == ActionType.ASK_CALLER ? "ASK" : a.type() == ActionType.LIST_REQUESTS ? "RECOVERY" : "ACTION";
        String state = a.open() ? "WAITING" : a.state() == Action.State.DONE ? "DONE" : "FAILED";
        return new Line("ACTION:" + a.intentKey(), at, kind, title(a, banks, freezes), result(a), state);
    }

    private static String title(Action a, Map<String, String> banks, List<CaseStore.FreezeRow> freezes) {
        JsonNode r = a.request();
        String freezeId = r.path("freeze_id").asText();
        CaseStore.FreezeRow freeze = freezes.stream().filter(f -> f.freezeId().equals(freezeId)).findFirst().orElse(null);
        String account = freeze != null ? freeze.accountId() : r.path("account_id").asText();
        long amount = freeze != null ? freeze.amount() : r.path("amount").asLong();
        String where = Words.account(account);
        String bank = Words.bank(banks.get(account));
        return switch (a.type()) {
            case ASK_CALLER -> "Asked the caller for " + asked(r.path("info").asText());
            case WATCH_ACCOUNT -> "Watching " + where + " at " + bank + " for " + r.path("minutes").asInt() + " minutes";
            case ESCALATE -> "Asked " + bank + " to approve a freeze of " + Words.tk(amount) + " in " + where;
            case REQUEST_FREEZE -> "Asked " + bank + " to " + (a.intentKey().startsWith("RENEW:") ? "extend the freeze of "
                    : "freeze ") + Words.tk(amount) + " in " + where;
            case CONFIRM_FREEZE -> "Asked " + bank + " to make the freeze of " + Words.tk(amount) + " in " + where + " permanent";
            case RELEASE_FREEZE -> "Asked " + bank + " to release " + Words.tk(amount) + " in " + where;
            case SEND_CODE -> "Sent a one-time code to the phone registered on " + where;
            case LIST_REQUESTS -> "Checked whether the bank had received our freeze request";
        };
    }

    private static String asked(String info) {
        return switch (info) {
            case "TRANSACTION_ID" -> "the transaction id";
            case "AMOUNT_AND_TIME" -> "the amount and the time";
            case "RECIPIENT" -> "the name of the receiver";
            case "PAYMENT_PROOF" -> "a proof of the payment";
            case "ONE_TIME_CODE" -> "the one-time code";
            case "RECENT_ACTIVITY" -> "recent activity on the account";
            case "POLICE_REPORT" -> "the police report";
            case "HOW_IT_HAPPENED" -> "what happened, in their own words";
            case "SOURCE_OF_MONEY" -> "where the money came from";
            default -> "more information";
        };
    }

    private static String result(Action a) {
        if (a.open()) {
            return a.state() == Action.State.UNKNOWN ? "The bank did not answer, so we are checking if it received this"
                    : a.attempts() > 1 && a.actionId() == null ? "The bank is not available, so we keep trying" : null;
        }
        if (a.state() == Action.State.REJECTED) {
            return "Refused: " + refusal(a.reason());
        }
        JsonNode r = a.result();
        return switch (a.type()) {
            case ASK_CALLER -> switch (r.path("status").asText()) {
                case "AVAILABLE" -> "The caller answered";
                case "LATER" -> "The caller will send it later";
                default -> "The caller does not have it";
            };
            case REQUEST_FREEZE -> r == null ? "Accepted" : "Accepted, " + (r.path("kind").asText().equals("TEMPORARY")
                    ? "temporary" : "permanent");
            case ESCALATE -> "Approved";
            case CONFIRM_FREEZE -> "Accepted, permanent";
            case RELEASE_FREEZE -> "Released";
            default -> null;
        };
    }

    private static String refusal(String reason) {
        return switch (reason == null ? "" : reason) {
            case "BASIS_INVALID" -> "the bank does not accept this rule as the basis";
            case "EVIDENCE_MISSING" -> "the bank needs other evidence";
            case "POLICE_REPORT_REQUIRED" -> "the bank needs a police report for this amount";
            case "OVER_LIMIT" -> "this is more than the bank allows in one request";
            case "WRONG_CHANNEL" -> "the request went to the wrong desk (day or night)";
            case "DUPLICATE_REQUEST" -> "the bank takes only one request for this account in a case";
            case "INSUFFICIENT_BALANCE" -> "the account no longer has this much free money";
            case "FREEZE_ENDED" -> "the freeze had already ended";
            case "" -> "the bank gave no reason";
            default -> "the request was not valid (" + reason + ")";
        };
    }

    private void closing(CaseRef ref) {
        db.sql("SELECT outcome, closed_at FROM cases WHERE run_key = ? AND id = ? AND closed_at IS NOT NULL")
                .params(ref.runKey(), ref.caseId())
                .query((rs, i) -> new Line("CLOSE", rs.getObject("closed_at", OffsetDateTime.class), "CLOSE",
                        "Closed the case", outcome(rs.getString("outcome")), "DONE")).optional()
                .ifPresent(line -> save(ref, line));
        db.sql("SELECT intent_key, at, state FROM replies WHERE run_key = ? AND case_id = ? AND at IS NOT NULL")
                .params(ref.runKey(), ref.caseId())
                .query((rs, i) -> new Line("REPLY:" + rs.getString("intent_key"), rs.getObject("at", OffsetDateTime.class),
                        "ACTION", "Told the caller where the case stands", null,
                        rs.getString("state").equals("DONE") ? "DONE" : "FAILED")).list()
                .forEach(line -> save(ref, line));
    }

    private static String outcome(String outcome) {
        return switch (outcome) {
            case "RECOVERED" -> "All the stolen money is frozen";
            case "PARTIAL" -> "Part of the stolen money is frozen";
            case "LOST" -> "None of the stolen money could be saved";
            case "DUPLICATE" -> "Another case already covers this payment";
            case "RELEASED" -> "The hold was released";
            case "RELEASE_REFUSED" -> "The money stays on hold";
            default -> "The records do not show enough to act on this report";
        };
    }

    private void save(CaseRef ref, Line line) {
        db.sql("""
                        INSERT INTO case_steps (run_key, case_id, step_key, at, kind, title, result, state)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT (run_key, case_id, step_key)
                        DO UPDATE SET result = excluded.result, state = excluded.state
                        WHERE (case_steps.result, case_steps.state) IS DISTINCT FROM (excluded.result, excluded.state)""")
                .params(Arrays.asList(ref.runKey(), ref.caseId(), line.key(), line.at(), line.kind(), line.title(),
                        line.result(), line.state())).update();
    }

    private static OffsetDateTime at(JsonNode event) {
        return OffsetDateTime.parse(event.path("at").asText());
    }

    private static String json(List<?> values) {
        ArrayNode array = CityJson.MAPPER.valueToTree(values);
        return array.toString();
    }
}
