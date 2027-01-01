package com.goldenhour.engine;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Wake a case at a city time. */
@Component
public class Timers {
    private final JdbcClient db;

    public Timers(JdbcClient db) {
        this.db = db;
    }

    /** Setting the same time again changes nothing; a new time arms the timer again. */
    public void set(CaseRef ref, String name, OffsetDateTime cityTime) {
        db.sql("""
                        INSERT INTO timers (run_key, case_id, name, due_at) VALUES (?, ?, ?, ?)
                        ON CONFLICT (run_key, case_id, name)
                        DO UPDATE SET due_at = excluded.due_at, fired_at = NULL
                        WHERE timers.due_at <> excluded.due_at""")
                .params(ref.runKey(), ref.caseId(), name, cityTime).update();
    }

    /** Marks due timers fired and returns their cases. A crash after this is covered at start-up. */
    List<CaseRef> fireDue(Run run) {
        OffsetDateTime now = run.cityNow();
        if (now == null) {
            return List.of();
        }
        var ids = db.sql("""
                        UPDATE timers SET fired_at = now()
                        WHERE run_key = ? AND fired_at IS NULL AND due_at <= ? RETURNING case_id""")
                .params(run.runKey(), now).query(Long.class).list();
        List<CaseRef> due = new ArrayList<>();
        ids.stream().distinct().forEach(id -> due.add(new CaseRef(run.runKey(), id)));
        return due;
    }
}
