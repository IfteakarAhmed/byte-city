package com.goldenhour.understand;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The cache, the cost of every call, and the daily count per model. */
@Component
class LlmStore {
    // Free-tier days end at midnight Pacific time.
    private static final ZoneId QUOTA_ZONE = ZoneId.of("America/Los_Angeles");

    private final JdbcClient db;

    LlmStore(JdbcClient db) {
        this.db = db;
    }

    Optional<JsonNode> cached(String hash) {
        return db.sql("SELECT result FROM llm_cache WHERE run_key = '' AND hash = ?").param(hash)
                .query(String.class).optional().map(json -> {
                    try {
                        return LlmHttp.tree(json);
                    } catch (Provider.Failed e) {
                        throw new IllegalStateException("bad JSON in the cache");
                    }
                });
    }

    void cache(String hash, String provider, String model, JsonNode result) {
        db.sql("INSERT INTO llm_cache (hash, provider, model, result) VALUES (?, ?, ?, ?::jsonb) ON CONFLICT DO NOTHING")
                .params(hash, provider, model, result.toString()).update();
    }

    void record(LlmContext context, LlmRequest.Purpose purpose, String provider, String model, int in, int out,
                LlmProperties.Price price, boolean ok) {
        double cost = price == null ? 0 : (in * price.input() + out * price.output()) / 1_000_000;
        db.sql("""
                        INSERT INTO llm_calls (run_key, case_id, message_id, purpose, provider, model, tokens_in,
                                               tokens_out, cost, ok)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(Arrays.asList(context.runKey(), context.caseId(), context.messageId(), purpose.name(), provider,
                        model, in, out, BigDecimal.valueOf(cost).setScale(6, RoundingMode.HALF_UP), ok))
                .update();
    }

    /** Takes one of today's requests. False when none is left. */
    boolean takeToday(String model, int perDay) {
        return db.sql("""
                        INSERT INTO llm_quota (model, day, used) VALUES (:model, :day, 1)
                        ON CONFLICT (run_key, model, day) DO UPDATE SET used = llm_quota.used + 1
                        WHERE llm_quota.used < :limit AND NOT llm_quota.exhausted""")
                .param("model", model).param("day", today()).param("limit", perDay).update() == 1;
    }

    void usedUp(String model) {
        db.sql("""
                        INSERT INTO llm_quota (model, day, exhausted) VALUES (?, ?, true)
                        ON CONFLICT (run_key, model, day) DO UPDATE SET exhausted = true""")
                .params(model, today()).update();
    }

    private static LocalDate today() {
        return LocalDate.now(QUOTA_ZONE);
    }
}
