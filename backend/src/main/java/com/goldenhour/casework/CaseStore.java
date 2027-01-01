package com.goldenhour.casework;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.CityData;
import com.goldenhour.city.CityJson;
import com.goldenhour.decide.FreezeState;
import com.goldenhour.decide.OtherReport;
import com.goldenhour.engine.CaseRef;
import com.goldenhour.trace.Theft;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The saved facts of a case. */
@Component
class CaseStore {
    private static final String REFS = "ARRAY(SELECT jsonb_array_elements_text(refs)) AS ref_list";

    private final JdbcClient db;

    CaseStore(JdbcClient db) {
        this.db = db;
    }

    record SavedTheft(Theft theft, String fromBank) {
    }

    record FreezeRow(String freezeId, String accountId, long amount, boolean temporary, String basis,
                     FreezeState.Status status, OffsetDateTime frozenAt, OffsetDateTime renewedAt,
                     OffsetDateTime endsAt, OffsetDateTime endedAt, Set<String> refs) {

        FreezeState state(boolean thisCase) {
            return new FreezeState(freezeId, accountId, amount, status, temporary, basis, thisCase, refs,
                    status == FreezeState.Status.STARTING ? null : frozenAt, endedAt);
        }
    }

    /** THEFT or RELEASE. Null for a case that no message was routed to yet. */
    String type(CaseRef ref) {
        return db.sql("SELECT type FROM cases WHERE run_key = ? AND id = ?").params(ref.runKey(), ref.caseId())
                .query((rs, i) -> rs.getString(1)).list().stream().filter(t -> t != null).findFirst().orElse(null);
    }

    void setType(CaseRef ref, String type) {
        db.sql("UPDATE cases SET type = ? WHERE run_key = ? AND id = ?").params(type, ref.runKey(), ref.caseId())
                .update();
    }

    /** Transfers reported stolen in any theft case of this run that we did not reject. */
    Set<String> stolenRefs(String runKey) {
        return new HashSet<>(db.sql("""
                        SELECT t.ref FROM case_thefts t JOIN cases c ON c.id = t.case_id
                        WHERE t.run_key = ? AND (c.outcome IS NULL OR c.outcome NOT IN ('REJECTED', 'DUPLICATE'))""")
                .param(runKey).query(String.class).list());
    }

    Set<String> suspects(String runKey) {
        return new HashSet<>(db.sql("SELECT account_id FROM case_accounts WHERE run_key = ? AND role = 'SUSPECT'")
                .param(runKey).query(String.class).list());
    }

    List<JsonNode> messages(CaseRef ref) {
        return json("""
                SELECT e.payload FROM inbox_events e JOIN case_messages m
                    ON m.run_key = e.run_key AND m.message_id = e.payload ->> 'id'
                WHERE e.run_key = ? AND e.kind = 'MESSAGE' AND m.case_id = ? ORDER BY e.n""", ref);
    }

    List<JsonNode> callerUpdates(CaseRef ref) {
        return json("""
                SELECT e.payload FROM inbox_events e JOIN case_messages m
                    ON m.run_key = e.run_key AND m.message_id = e.payload ->> 'message_id'
                WHERE e.run_key = ? AND e.kind = 'CALLER_UPDATE' AND m.case_id = ? ORDER BY e.n""", ref);
    }

    private List<JsonNode> json(String sql, CaseRef ref) {
        return db.sql(sql).params(ref.runKey(), ref.caseId()).query(String.class).list().stream()
                .map(CaseStore::tree).toList();
    }

    List<SavedTheft> thefts(CaseRef ref) {
        return db.sql("SELECT * FROM case_thefts WHERE run_key = ? AND case_id = ? ORDER BY at, ref")
                .params(ref.runKey(), ref.caseId())
                .query((rs, i) -> new SavedTheft(new Theft(rs.getString("ref"), time(rs, "at"), rs.getLong("amount"),
                        rs.getString("from_account"), rs.getString("to_account"), rs.getString("to_bank")),
                        rs.getString("from_bank"))).list();
    }

    void saveThefts(CaseRef ref, List<SavedTheft> thefts, String victimId) {
        for (SavedTheft t : thefts) {
            db.sql("""
                            INSERT INTO case_thefts (run_key, case_id, ref, at, amount, from_account, from_bank,
                                                     to_account, to_bank, victim_id)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                            ON CONFLICT (run_key, case_id, ref) DO UPDATE SET victim_id = excluded.victim_id""")
                    .params(ref.runKey(), ref.caseId(), t.theft().ref(), t.theft().at(), t.theft().amount(),
                            t.theft().fromAccount(), t.fromBank(), t.theft().toAccount(), t.theft().toBank(), victimId)
                    .update();
        }
    }

    /** What intake found. The case's first look fills in who the victim is. */
    void saveNewThefts(CaseRef ref, List<SavedTheft> thefts, String victimId) {
        List<String> known = thefts(ref).stream().map(t -> t.theft().ref()).toList();
        saveThefts(ref, thefts.stream().filter(t -> !known.contains(t.theft().ref())).toList(), victimId);
    }

    /** An earlier case of this run with one of the same transfers, or null. */
    Long duplicateOf(CaseRef ref) {
        return db.sql("""
                        SELECT min(o.case_id) FROM case_thefts o
                        JOIN case_thefts mine ON mine.run_key = o.run_key AND mine.ref = o.ref
                        JOIN cases c ON c.id = o.case_id
                        WHERE mine.run_key = ? AND mine.case_id = ? AND o.case_id < mine.case_id
                          AND (c.outcome IS NULL OR c.outcome NOT IN ('REJECTED', 'DUPLICATE'))""")
                .params(ref.runKey(), ref.caseId()).query((rs, i) -> rs.getObject(1, Long.class)).list().getFirst();
    }

    /** Theft cases of other victims in this run, with the accounts we suspect there. */
    List<OtherReport> otherReports(CaseRef ref) {
        return db.sql("""
                        SELECT min(t.victim_id) AS victim, array_agg(DISTINCT t.ref) AS refs,
                               ARRAY(SELECT account_id FROM case_accounts a
                                     WHERE a.case_id = t.case_id AND a.role = 'SUSPECT') AS accounts
                        FROM case_thefts t JOIN cases c ON c.id = t.case_id
                        WHERE t.run_key = ? AND t.case_id <> ?
                          AND (c.outcome IS NULL OR c.outcome NOT IN ('REJECTED', 'DUPLICATE'))
                        GROUP BY t.case_id""")
                .params(ref.runKey(), ref.caseId())
                .query((rs, i) -> new OtherReport(rs.getString("victim"), set(rs, "refs"), set(rs, "accounts"))).list();
    }

    List<FreezeRow> freezes(CaseRef ref) {
        return db.sql("SELECT *, " + REFS + " FROM freezes WHERE run_key = ? AND case_id = ? ORDER BY frozen_at, freeze_id")
                .params(ref.runKey(), ref.caseId()).query(CaseStore::freeze).list();
    }

    List<FreezeRow> freezesOfRun(CaseRef ref) {
        return db.sql("SELECT *, " + REFS + " FROM freezes WHERE run_key = ?")
                .param(ref.runKey()).query(CaseStore::freeze).list();
    }

    /** The bank's own view wins: an event about this freeze may be late or lost. */
    FreezeRow sync(CaseRef ref, FreezeRow row, CityData.Freeze live) {
        FreezeState.Status status = FreezeState.Status.valueOf(live.status());
        boolean temporary = "TEMPORARY".equals(live.kind());
        if (status == row.status() && temporary == row.temporary()) {
            return row;
        }
        boolean ended = status == FreezeState.Status.LAPSED || status == FreezeState.Status.RELEASED;
        OffsetDateTime endedAt = !ended ? null : row.endedAt() != null ? row.endedAt() : row.endsAt();
        db.sql("UPDATE freezes SET status = ?, kind = ?, ended_at = ? WHERE run_key = ? AND freeze_id = ?")
                .params(Arrays.asList(status.name(), live.kind(), endedAt, ref.runKey(), row.freezeId())).update();
        return new FreezeRow(row.freezeId(), row.accountId(), row.amount(), temporary, row.basis(), status,
                row.frozenAt(), row.renewedAt(), row.endsAt(), endedAt, row.refs());
    }

    OffsetDateTime endsAt(CaseRef ref, FreezeRow row, Integer minutes) {
        if (minutes == null || row.renewedAt() == null) {
            return row.endsAt();
        }
        OffsetDateTime endsAt = row.renewedAt().plusMinutes(minutes);
        db.sql("UPDATE freezes SET ends_at = ? WHERE run_key = ? AND freeze_id = ? AND ends_at IS DISTINCT FROM ?")
                .params(endsAt, ref.runKey(), row.freezeId(), endsAt).update();
        return endsAt;
    }

    private static FreezeRow freeze(ResultSet rs, int i) throws SQLException {
        return new FreezeRow(rs.getString("freeze_id"), rs.getString("account_id"), rs.getLong("amount"),
                "TEMPORARY".equals(rs.getString("kind")), rs.getString("basis"),
                FreezeState.Status.valueOf(rs.getString("status")), time(rs, "frozen_at"), time(rs, "renewed_at"),
                time(rs, "ends_at"), time(rs, "ended_at"), set(rs, "ref_list"));
    }

    private static OffsetDateTime time(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class);
    }

    private static Set<String> set(ResultSet rs, String column) throws SQLException {
        return Set.copyOf(Arrays.asList((String[]) rs.getArray(column).getArray()));
    }

    static JsonNode tree(String json) {
        try {
            return CityJson.MAPPER.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("bad JSON in the database");
        }
    }
}
