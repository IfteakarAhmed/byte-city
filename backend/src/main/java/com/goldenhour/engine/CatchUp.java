package com.goldenhour.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.CityClient;
import com.goldenhour.city.CityException;
import com.goldenhour.city.ErrorCode;
import com.goldenhour.intake.Intake;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Reads the events we missed. */
@Component
class CatchUp {
    private static final Logger log = LoggerFactory.getLogger(CatchUp.class);

    private final CityClient city;
    private final Intake intake;
    private final Runs runs;
    private final JdbcClient db;

    CatchUp(CityClient city, Intake intake, Runs runs, JdbcClient db) {
        this.city = city;
        this.intake = intake;
        this.runs = runs;
        this.db = db;
    }

    void read(String runKey) {
        Run run = runs.get(runKey);
        if (run.ended() || !runs.isCurrent(run)) {
            return;
        }
        try {
            long last = runs.lastWithoutGap(runKey);
            // One event of overlap shows whether the city still has the same run under this id.
            List<JsonNode> events = city.inbox(run.runId(), Math.max(0, last - 1)).events();
            if (last > 0 && (events.isEmpty() || !saved(runKey, last, events.get(0)))) {
                events = city.inbox(run.runId(), 0).events();
            }
            events.forEach(event -> intake.accept(event, true));
        } catch (CityException e) {
            log.warn("run {}: inbox not read, {}", runKey, e.code());
            if (e.code() == ErrorCode.RUN_NOT_FOUND) {
                runs.end(runKey);
            }
        }
    }

    private boolean saved(String runKey, long n, JsonNode event) {
        return db.sql("SELECT EXISTS (SELECT 1 FROM inbox_events WHERE run_key = ? AND n = ? AND payload = ?::jsonb)")
                .params(runKey, n, event.toString()).query(Boolean.class).single();
    }
}
