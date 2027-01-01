package com.goldenhour.engine;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class Cases {
    private final JdbcClient db;
    private final TransactionTemplate tx;

    public Cases(JdbcClient db, TransactionTemplate tx) {
        this.db = db;
        this.tx = tx;
    }

    /** The case that holds this message. A new message gets a case of its own until something joins them. */
    public CaseRef forMessage(String runKey, String messageId) {
        return tx.execute(status -> {
            db.sql("SELECT pg_advisory_xact_lock(hashtext(?))::text")
                    .param(runKey + "|" + messageId).query(String.class).single();
            return byMessage(runKey, messageId).orElseGet(() -> open(runKey, messageId));
        });
    }

    public void join(CaseRef ref, String messageId) {
        db.sql("INSERT INTO case_messages (run_key, message_id, case_id) VALUES (?, ?, ?)")
                .params(ref.runKey(), messageId, ref.caseId()).update();
    }

    private CaseRef open(String runKey, String messageId) {
        long id = db.sql("INSERT INTO cases (run_key) VALUES (?) RETURNING id")
                .param(runKey).query(Long.class).single();
        db.sql("INSERT INTO case_messages (run_key, message_id, case_id) VALUES (?, ?, ?)")
                .params(runKey, messageId, id).update();
        return new CaseRef(runKey, id);
    }

    public Optional<CaseRef> byMessage(String runKey, String messageId) {
        return find("SELECT case_id FROM case_messages WHERE run_key = ? AND message_id = ?", runKey, messageId);
    }

    public Optional<CaseRef> byActionId(String runKey, String actionId) {
        return find("SELECT case_id FROM actions WHERE run_key = ? AND action_id = ?", runKey, actionId);
    }

    public Optional<CaseRef> byFreeze(String runKey, String freezeId) {
        return find("SELECT case_id FROM freezes WHERE run_key = ? AND freeze_id = ?", runKey, freezeId);
    }

    public Optional<CaseRef> byCityCase(String runKey, String cityCaseId) {
        return find("SELECT id FROM cases WHERE run_key = ? AND city_case_id = ? ORDER BY id LIMIT 1",
                runKey, cityCaseId);
    }

    public List<CaseRef> open(String runKey) {
        return db.sql("SELECT id FROM cases WHERE run_key = ? AND closed_at IS NULL ORDER BY id")
                .param(runKey).query(Long.class).list().stream()
                .map(id -> new CaseRef(runKey, id)).toList();
    }

    public CaseFile get(CaseRef ref) {
        return db.sql("SELECT city_case_id, closed_at FROM cases WHERE run_key = ? AND id = ?")
                .params(ref.runKey(), ref.caseId())
                .query((rs, i) -> new CaseFile(ref, rs.getString("city_case_id"), rs.getObject("closed_at") != null))
                .single();
    }

    public List<String> messages(CaseRef ref, boolean onlyNotInCity) {
        return db.sql("""
                        SELECT message_id FROM case_messages
                        WHERE run_key = ? AND case_id = ? AND (NOT in_city OR NOT ?) ORDER BY message_id""")
                .params(ref.runKey(), ref.caseId(), onlyNotInCity).query(String.class).list();
    }

    /** Open cases that nothing has looked at for a while, so a lost signal cannot leave one behind. */
    List<CaseRef> neglected(String runKey, Duration age) {
        return db.sql("""
                        SELECT id FROM cases WHERE run_key = ? AND closed_at IS NULL
                          AND (evaluated_at IS NULL OR evaluated_at < now() - make_interval(secs => ?)) ORDER BY id""")
                .params(runKey, (double) age.toSeconds()).query(Long.class).list().stream()
                .map(id -> new CaseRef(runKey, id)).toList();
    }

    void markEvaluated(CaseRef ref) {
        db.sql("UPDATE cases SET evaluated_at = now() WHERE run_key = ? AND id = ?")
                .params(ref.runKey(), ref.caseId()).update();
    }

    record Reply(long id, String messageId, String text) {
    }

    void planReply(CaseRef ref, Plan.Note note) {
        db.sql("""
                        INSERT INTO replies (run_key, case_id, intent_key, message_id, text) VALUES (?, ?, ?, ?, ?)
                        ON CONFLICT (run_key, case_id, intent_key) DO NOTHING""")
                .params(ref.runKey(), ref.caseId(), note.key(), note.messageId(), note.text()).update();
    }

    List<Reply> repliesToSend(CaseRef ref) {
        return db.sql("SELECT id, message_id, text FROM replies WHERE run_key = ? AND case_id = ? AND state = 'PLANNED'")
                .params(ref.runKey(), ref.caseId())
                .query((rs, i) -> new Reply(rs.getLong("id"), rs.getString("message_id"), rs.getString("text"))).list();
    }

    void finishReply(Reply reply, String state, OffsetDateTime at) {
        db.sql("UPDATE replies SET state = ?, at = ? WHERE id = ?").params(state, at, reply.id()).update();
    }

    void saveClosing(CaseRef ref, Plan.Closing closing) {
        db.sql("""
                        UPDATE cases SET outcome = ?, message_to_caller = ?, report_to_bank = ?
                        WHERE run_key = ? AND id = ?""")
                .params(closing.outcome(), closing.messageToCaller(), closing.reportToBank(), ref.runKey(), ref.caseId())
                .update();
    }

    void markClosed(CaseRef ref, OffsetDateTime at) {
        db.sql("UPDATE cases SET status = 'CLOSED', closed_at = ? WHERE run_key = ? AND id = ?")
                .params(at, ref.runKey(), ref.caseId()).update();
    }

    void setCityCase(CaseRef ref, String cityCaseId) {
        db.sql("UPDATE cases SET city_case_id = ? WHERE run_key = ? AND id = ?")
                .params(cityCaseId, ref.runKey(), ref.caseId()).update();
    }

    void markInCity(CaseRef ref, String messageId) {
        db.sql("UPDATE case_messages SET in_city = true WHERE run_key = ? AND message_id = ?")
                .params(ref.runKey(), messageId).update();
    }

    private Optional<CaseRef> find(String sql, String runKey, String value) {
        return db.sql(sql).params(runKey, value).query(Long.class).optional()
                .map(id -> new CaseRef(runKey, id));
    }
}
