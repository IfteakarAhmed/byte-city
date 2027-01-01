package com.goldenhour.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.CityProperties;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Keeps runs apart. run_key = city URL + run_id + generation, because a restarted city uses R-1 again.
 * The methods that choose a run must be called under the intake lock.
 */
@Component
public class Runs {
    private static final String LATEST = """
             NOT EXISTS (SELECT 1 FROM runs newer WHERE newer.city_url = r.city_url
                         AND newer.run_id = r.run_id AND newer.generation > r.generation)""";

    private final JdbcClient db;
    private final CityProperties city;

    public Runs(JdbcClient db, CityProperties city) {
        this.db = db;
        this.city = city;
    }

    public Run get(String runKey) {
        return db.sql("SELECT * FROM runs WHERE run_key = ?").param(runKey).query(Runs::row).single();
    }

    public Optional<Run> latest(String runId) {
        return db.sql("SELECT * FROM runs WHERE city_url = ? AND run_id = ? ORDER BY generation DESC LIMIT 1")
                .params(city.url(), runId).query(Runs::row).optional();
    }

    /** Latest generation of each run of this city that has not ended. */
    public List<Run> active() {
        return db.sql("SELECT * FROM runs r WHERE city_url = ? AND status <> 'ENDED' AND " + LATEST)
                .param(city.url()).query(Runs::row).list();
    }

    public boolean isCurrent(Run run) {
        return latest(run.runId()).map(l -> l.runKey().equals(run.runKey())).orElse(false);
    }

    public String latestOrFirst(String runId) {
        return latest(runId).map(Run::runKey).orElseGet(() -> create(runId, 1));
    }

    public String forBankJoined(String runId, long n, String bank, String token) {
        Optional<String> knownToken = db.sql("""
                        SELECT b.run_key FROM banks b JOIN runs r ON r.run_key = b.run_key
                        WHERE r.city_url = ? AND r.run_id = ? AND b.bank = ? AND b.token = ?
                        ORDER BY r.generation DESC LIMIT 1""")
                .params(city.url(), runId, bank, token).query(String.class).optional();
        if (knownToken.isPresent()) {
            return knownToken.get();
        }
        Optional<Run> latest = latest(runId);
        String runKey = latest.isEmpty() ? create(runId, 1)
                : startsNewGeneration(latest.get(), n, bank) ? create(runId, latest.get().generation() + 1)
                : latest.get().runKey();
        db.sql("INSERT INTO banks (run_key, bank, token) VALUES (?, ?, ?)").params(runKey, bank, token).update();
        return runKey;
    }

    // The token is already known to be new.
    private boolean startsNewGeneration(Run latest, long n, String bank) {
        if (!latest.status().equals("JOINING")) {
            return true;
        }
        return db.sql("""
                        SELECT EXISTS (SELECT 1 FROM banks WHERE run_key = :run AND bank = :bank)
                            OR EXISTS (SELECT 1 FROM inbox_events WHERE run_key = :run AND n = :n)""")
                .param("run", latest.runKey()).param("bank", bank).param("n", n)
                .query(Boolean.class).single();
    }

    private String create(String runId, int generation) {
        String runKey = city.url() + "|" + runId + "|" + generation;
        db.sql("INSERT INTO runs (run_key, city_url, run_id, generation) VALUES (?, ?, ?, ?)")
                .params(runKey, city.url(), runId, generation).update();
        return runKey;
    }

    /** Takes from a new event what it says about the run: start, end and city time. */
    public void note(String runKey, String kind, JsonNode event) {
        OffsetDateTime at = time(event, "at");
        if (kind.equals("RUN_STARTED")) {
            db.sql("""
                            UPDATE runs SET status = CASE WHEN status = 'ENDED' THEN status ELSE 'RUNNING' END,
                                starts_at = ?, ends_at = ?, seconds_per_minute = ?,
                                city_anchor = ?, real_anchor = ?
                            WHERE run_key = ?""")
                    .params(time(event, "starts_at"), time(event, "ends_at"),
                            event.path("seconds_per_minute").asInt(), at, OffsetDateTime.now(), runKey)
                    .update();
            return;
        }
        if (kind.equals("RUN_ENDED")) {
            end(runKey);
        }
        advanceClock(runKey, at);
    }

    /** City time seen from the city. The clock only moves forward, so a late event cannot set it back. */
    public void advanceClock(String runKey, OffsetDateTime at) {
        Run run = get(runKey);
        OffsetDateTime estimate = run.cityNow();
        if (at != null && estimate != null && at.isAfter(estimate)) {
            db.sql("UPDATE runs SET city_anchor = ?, real_anchor = ? WHERE run_key = ?")
                    .params(at, OffsetDateTime.now(), runKey).update();
        }
    }

    public void end(String runKey) {
        db.sql("UPDATE runs SET status = 'ENDED' WHERE run_key = ?").param(runKey).update();
    }

    /** The highest n up to which no event is missing. n starts at 1. */
    public long lastWithoutGap(String runKey) {
        return db.sql("""
                        SELECT CASE WHEN min(n) > 1 THEN 0 ELSE coalesce(min(n) FILTER (WHERE next IS DISTINCT FROM n + 1), 0) END
                        FROM (SELECT n, lead(n) OVER (ORDER BY n) AS next FROM inbox_events WHERE run_key = ?) e""")
                .param(runKey).query(Long.class).single();
    }

    private static OffsetDateTime time(JsonNode event, String field) {
        String value = event.path(field).asText("");
        return value.isEmpty() ? null : OffsetDateTime.parse(value);
    }

    private static Run row(ResultSet rs, int index) throws SQLException {
        return new Run(rs.getString("run_key"), rs.getString("run_id"), rs.getInt("generation"),
                rs.getString("status"), rs.getObject("ends_at", OffsetDateTime.class),
                rs.getObject("seconds_per_minute", Integer.class),
                rs.getObject("city_anchor", OffsetDateTime.class), rs.getObject("real_anchor", OffsetDateTime.class));
    }
}
