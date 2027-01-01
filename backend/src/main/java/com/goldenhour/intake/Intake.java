package com.goldenhour.intake;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.CityProperties;
import com.goldenhour.engine.Counters;
import com.goldenhour.engine.Runs;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Saves an event under the right run, once. Used for pushed events and for inbox catch-up. */
@Component
public class Intake {
    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final CityProperties city;
    private final Runs runs;
    private final Counters counters;
    private final ApplicationEventPublisher publisher;

    public Intake(JdbcClient db, TransactionTemplate tx, CityProperties city, Runs runs, Counters counters,
                  ApplicationEventPublisher publisher) {
        this.db = db;
        this.tx = tx;
        this.city = city;
        this.runs = runs;
        this.counters = counters;
        this.publisher = publisher;
    }

    public void accept(JsonNode event, boolean caughtUp) {
        String runId = event.path("run_id").asText("");
        String kind = event.path("kind").asText("");
        if (runId.isEmpty() || kind.isEmpty() || !event.path("n").canConvertToLong()) {
            throw new IllegalArgumentException("not an event");
        }
        long n = event.path("n").asLong();
        if (kind.equals("CONNECTION_CHECK")) {
            return;
        }
        Saved saved = tx.execute(status -> save(runId, n, kind, event, caughtUp));
        if (saved != null) {
            publisher.publishEvent(saved);
        }
    }

    private Saved save(String runId, long n, String kind, JsonNode event, boolean caughtUp) {
        // The run is chosen under a lock, and before dedupe.
        db.sql("SELECT pg_advisory_xact_lock(hashtext(?))::text")
                .param(city.url() + "|" + runId).query(String.class).single();
        String runKey = kind.equals("BANK_JOINED")
                ? runs.forBankJoined(runId, n, event.path("bank").asText(), event.path("token").asText())
                : runs.latestOrFirst(runId);

        boolean added = db.sql("""
                        INSERT INTO inbox_events (run_key, n, kind, payload) VALUES (?, ?, ?, ?::jsonb)
                        ON CONFLICT (run_key, n) DO NOTHING""")
                .params(runKey, n, kind, event.toString())
                .update() == 1;
        if (!added) {
            if (!caughtUp) {
                counters.increment(runKey, Counters.DUPLICATES_IGNORED);
            }
            return null;
        }
        if (caughtUp) {
            counters.increment(runKey, Counters.EVENTS_RECOVERED);
        }
        runs.note(runKey, kind, event);
        boolean gap = !caughtUp && n > runs.lastWithoutGap(runKey) + 1;
        return new Saved(runKey, kind, event.path("bank").asText(null), gap);
    }
}
