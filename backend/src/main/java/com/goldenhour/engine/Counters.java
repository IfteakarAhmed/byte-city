package com.goldenhour.engine;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class Counters {
    public static final String DUPLICATES_IGNORED = "duplicates_ignored";
    public static final String EVENTS_RECOVERED = "events_recovered";
    public static final String BANK_DOWN_RETRIES = "bank_down_retries";
    public static final String UNKNOWN_RESOLVED = "unknown_resolved";
    public static final String RESTARTS = "restarts";

    private final JdbcClient db;

    public Counters(JdbcClient db) {
        this.db = db;
    }

    public void increment(String runKey, String name) {
        db.sql("""
                        INSERT INTO counters (run_key, name, value) VALUES (?, ?, 1)
                        ON CONFLICT (run_key, name) DO UPDATE SET value = counters.value + 1""")
                .params(runKey, name)
                .update();
    }

    public long value(String runKey, String name) {
        return db.sql("SELECT value FROM counters WHERE run_key = ? AND name = ?")
                .params(runKey, name).query(Long.class).optional().orElse(0L);
    }
}
