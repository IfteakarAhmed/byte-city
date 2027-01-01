package com.goldenhour.engine;

import com.goldenhour.city.CityClient;
import com.goldenhour.city.CityException;
import com.goldenhour.city.ErrorCode;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Sends a bank its token back. The clock waits for this. */
@Component
class Connector {
    private static final Logger log = LoggerFactory.getLogger(Connector.class);

    private final JdbcClient db;
    private final CityClient city;
    private final Runs runs;

    Connector(JdbcClient db, CityClient city, Runs runs) {
        this.db = db;
        this.city = city;
        this.runs = runs;
    }

    record Pending(String runKey, String bank) {
    }

    java.util.List<Pending> pending(Run run) {
        return db.sql("SELECT bank FROM banks WHERE run_key = ? AND connected_at IS NULL AND failed_code IS NULL")
                .param(run.runKey()).query(String.class).list().stream()
                .map(bank -> new Pending(run.runKey(), bank)).toList();
    }

    void connect(Pending pending) {
        Run run = runs.get(pending.runKey());
        if (!runs.isCurrent(run)) {
            return;
        }
        Optional<String> token = db.sql(
                        "SELECT token FROM banks WHERE run_key = ? AND bank = ? AND connected_at IS NULL")
                .params(pending.runKey(), pending.bank()).query(String.class).optional();
        if (token.isEmpty()) {
            return;
        }
        try {
            city.connect(run.runId(), pending.bank(), token.get());
            db.sql("UPDATE banks SET connected_at = now() WHERE run_key = ? AND bank = ?")
                    .params(pending.runKey(), pending.bank()).update();
            log.info("run {}: connected {}", pending.runKey(), pending.bank());
        } catch (CityException e) {
            log.warn("run {}: connecting {} failed, {}", pending.runKey(), pending.bank(), e.code());
            if (e.code() == ErrorCode.TOKEN_INVALID || e.code() == ErrorCode.RUN_FINISHED
                    || e.code() == ErrorCode.RUN_NOT_FOUND) {
                db.sql("UPDATE banks SET failed_code = ? WHERE run_key = ? AND bank = ?")
                        .params(e.code().name(), pending.runKey(), pending.bank()).update();
            }
        }
    }
}
