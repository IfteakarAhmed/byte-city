package com.goldenhour.engine;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.ActionType;
import com.goldenhour.city.CityJson;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Every action is a row here before it is sent. Each method commits at once. */
@Component
public class ActionLog {
    private final JdbcClient db;
    private final Counters counters;

    public ActionLog(JdbcClient db, Counters counters) {
        this.db = db;
        this.counters = counters;
    }

    public void plan(CaseRef ref, Intent intent) {
        insert(ref, intent, null);
    }

    void planCheck(CaseRef ref, Intent intent, long checksAction) {
        insert(ref, intent, checksAction);
    }

    private void insert(CaseRef ref, Intent intent, Long checksAction) {
        db.sql("""
                        INSERT INTO actions (run_key, case_id, intent_key, type, request, idempotency_key, checks_action)
                        VALUES (?, ?, ?, ?, ?::jsonb, ?, ?)
                        ON CONFLICT (run_key, case_id, intent_key) DO NOTHING""")
                .params(ref.runKey(), ref.caseId(), intent.key(), intent.action().type().name(),
                        write(intent.action()), UUID.randomUUID().toString(), checksAction)
                .update();
    }

    public List<Action> ofCase(CaseRef ref) {
        return db.sql("SELECT * FROM actions WHERE run_key = ? AND case_id = ? ORDER BY id")
                .params(ref.runKey(), ref.caseId()).query(ActionLog::row).list();
    }

    Optional<Action> byActionId(String runKey, String actionId) {
        return db.sql("SELECT * FROM actions WHERE run_key = ? AND action_id = ?")
                .params(runKey, actionId).query(ActionLog::row).optional();
    }

    Optional<Action> checkOf(long actionRowId) {
        return db.sql("SELECT * FROM actions WHERE checks_action = ? ORDER BY id DESC LIMIT 1")
                .param(actionRowId).query(ActionLog::row).optional();
    }

    /** Due rows in one state. */
    List<Action> due(CaseRef ref, Action.State state) {
        return db.sql("""
                        SELECT * FROM actions WHERE run_key = ? AND case_id = ? AND state = ?
                          AND next_try_at <= now() ORDER BY id""")
                .params(ref.runKey(), ref.caseId(), state.name()).query(ActionLog::row).list();
    }

    List<CaseRef> casesWithDueWork(String runKey) {
        return db.sql("""
                        SELECT DISTINCT case_id FROM actions WHERE run_key = ? AND state IN ('PLANNED', 'UNKNOWN')
                          AND next_try_at <= now()""")
                .param(runKey).query(Long.class).list().stream().map(id -> new CaseRef(runKey, id)).toList();
    }

    /** Called with the case locked, so a SENT row without an id was left behind by a crash or a lost answer. */
    void markAbandoned(CaseRef ref) {
        db.sql("""
                        UPDATE actions SET state = 'UNKNOWN', uncertain = true, next_try_at = now()
                        WHERE run_key = ? AND case_id = ? AND state = 'SENT' AND action_id IS NULL
                          AND NOT received_by_bank""")
                .params(ref.runKey(), ref.caseId()).update();
    }

    /**
     * At start-up nothing is in flight, so a SENT row without an id may or may not have happened. A PLANNED
     * row never left: rows are marked SENT, and committed, before the request goes out.
     */
    void markAllAbandoned() {
        db.sql("""
                UPDATE actions SET state = 'UNKNOWN', uncertain = true, next_try_at = now()
                WHERE state = 'SENT' AND action_id IS NULL AND NOT received_by_bank""").update();
    }

    void sending(Action action, OffsetDateTime cityNow) {
        db.sql("""
                        UPDATE actions SET state = 'SENT', attempts = attempts + 1,
                            city_sent_at = coalesce(city_sent_at, ?) WHERE id = ?""")
                .params(cityNow, action.id()).update();
    }

    /** The city has it and gave it an id. Returns the row as it is now. */
    Action accepted(Action action, String actionId, OffsetDateTime readyAt) {
        boolean wasUnknown = db.sql("SELECT uncertain FROM actions WHERE id = ?")
                .param(action.id()).query(Boolean.class).single();
        db.sql("""
                        UPDATE actions SET state = 'SENT', action_id = ?, ready_at = ?, uncertain = false
                        WHERE id = ?""")
                .params(actionId, readyAt, action.id()).update();
        if (wasUnknown) {
            counters.increment(action.ref().runKey(), Counters.UNKNOWN_RESOLVED);
        }
        return byActionId(action.ref().runKey(), actionId).orElseThrow();
    }

    /** It did not happen: same row, same key, later. */
    void notDone(Action action, Duration delay) {
        db.sql("""
                        UPDATE actions SET state = 'PLANNED', city_sent_at = NULL,
                            next_try_at = now() + make_interval(secs => ?) WHERE id = ?""")
                .params(seconds(delay), action.id()).update();
    }

    void unknown(Action action, Duration delay) {
        db.sql("""
                        UPDATE actions SET state = 'UNKNOWN', uncertain = true,
                            next_try_at = now() + make_interval(secs => ?) WHERE id = ?""")
                .params(seconds(delay), action.id()).update();
    }

    void checkLater(Action action, Duration delay) {
        db.sql("UPDATE actions SET next_try_at = now() + make_interval(secs => ?) WHERE id = ?")
                .params(seconds(delay), action.id()).update();
    }

    void resend(Action action) {
        db.sql("UPDATE actions SET state = 'PLANNED', next_try_at = now() WHERE id = ?")
                .param(action.id()).update();
    }

    /** The bank has it. After a lost answer no event brings the result, so we must keep looking for it. */
    void confirmedReceived(Action action, Duration lookAgain) {
        db.sql("UPDATE actions SET received_by_bank = true WHERE id = ?").param(action.id()).update();
        checkLater(action, lookAgain);
        countResolved(action);
    }

    void finish(Action action, Action.State state, String reason, JsonNode result) {
        countResolved(action);
        db.sql("UPDATE actions SET state = ?, reason = ?, result = ?::jsonb WHERE id = ?")
                .params(state.name(), reason, result == null ? null : result.toString(), action.id())
                .update();
    }

    private void countResolved(Action action) {
        int changed = db.sql("UPDATE actions SET uncertain = false WHERE id = ? AND uncertain")
                .param(action.id()).update();
        if (changed == 1) {
            counters.increment(action.ref().runKey(), Counters.UNKNOWN_RESOLVED);
        }
    }

    private static double seconds(Duration delay) {
        return delay.toMillis() / 1000.0;
    }

    private static String write(Object value) {
        try {
            return CityJson.MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot write an action");
        }
    }

    private static JsonNode tree(String json) {
        if (json == null) {
            return null;
        }
        try {
            return CityJson.MAPPER.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("bad JSON in the action log");
        }
    }

    private static Action row(ResultSet rs, int index) throws SQLException {
        return new Action(rs.getLong("id"), new CaseRef(rs.getString("run_key"), rs.getLong("case_id")),
                rs.getString("intent_key"), ActionType.valueOf(rs.getString("type")),
                tree(rs.getString("request")), rs.getString("idempotency_key"),
                Action.State.valueOf(rs.getString("state")), rs.getString("action_id"),
                rs.getObject("city_sent_at", OffsetDateTime.class),
                rs.getObject("ready_at", OffsetDateTime.class), rs.getInt("attempts"),
                rs.getBoolean("received_by_bank"), rs.getObject("checks_action", Long.class),
                rs.getString("reason"),
                tree(rs.getString("result")));
    }
}
