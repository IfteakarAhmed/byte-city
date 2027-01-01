package com.goldenhour.portal;

import com.goldenhour.engine.Run;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Resolves runs for portal endpoints (defaulting to the newest run when omitted). */
@Component
class RunLookup {
    private final JdbcClient db;

    RunLookup(JdbcClient db) {
        this.db = db;
    }

    record Row(String runKey, String runId, int generation, String status, OffsetDateTime startsAt,
               OffsetDateTime endsAt, Integer secondsPerMinute, OffsetDateTime cityAnchor,
               OffsetDateTime realAnchor, OffsetDateTime createdAt) {

        OffsetDateTime startedAt() {
            return startsAt != null ? startsAt : createdAt;
        }

        OffsetDateTime cityNow() {
            if ("ENDED".equals(status) && endsAt != null) {
                return endsAt;
            }
            Run engineRun = new Run(runKey, runId, generation, status, endsAt, secondsPerMinute, cityAnchor, realAnchor);
            OffsetDateTime estimated = engineRun.cityNow();
            if (estimated != null) {
                return endsAt != null && estimated.isAfter(endsAt) ? endsAt : estimated;
            }
            return startsAt != null ? startsAt : createdAt;
        }
    }

    List<Row> allNewestFirst() {
        return db.sql("SELECT * FROM runs ORDER BY created_at DESC, run_key DESC")
                .query(RunLookup::row).list();
    }

    Optional<Row> resolve(String requested) {
        if (requested == null || requested.isBlank()) {
            return db.sql("SELECT * FROM runs ORDER BY created_at DESC, run_key DESC LIMIT 1")
                    .query(RunLookup::row).optional();
        }
        return Optional.of(db.sql("SELECT * FROM runs WHERE run_key = ?")
                .param(requested).query(RunLookup::row).optional()
                .orElseThrow(() -> new PortalException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Run not found.")));
    }

    private static Row row(ResultSet rs, int index) throws SQLException {
        return new Row(rs.getString("run_key"), rs.getString("run_id"), rs.getInt("generation"),
                rs.getString("status"), rs.getObject("starts_at", OffsetDateTime.class),
                rs.getObject("ends_at", OffsetDateTime.class), rs.getObject("seconds_per_minute", Integer.class),
                rs.getObject("city_anchor", OffsetDateTime.class), rs.getObject("real_anchor", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class));
    }
}
