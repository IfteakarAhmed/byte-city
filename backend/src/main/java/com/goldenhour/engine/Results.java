package com.goldenhour.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.CityJson;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Turns the answer to an action into saved facts. Applying one answer twice changes nothing. */
@Component
class Results {
    private final JdbcClient db;
    private final ActionLog actions;
    private final Runs runs;

    Results(JdbcClient db, ActionLog actions, Runs runs) {
        this.db = db;
        this.actions = actions;
        this.runs = runs;
    }

    /** For a row that just got its id: its result event may have come first. */
    void settle(Action action) {
        saved(action.ref().runKey(), action.actionId()).ifPresent(result -> apply(action, result));
    }

    private Optional<JsonNode> saved(String runKey, String actionId) {
        return db.sql("""
                        SELECT payload -> 'result' FROM inbox_events
                        WHERE run_key = ? AND kind = 'ACTION_RESULT' AND payload ->> 'action_id' = ?
                        ORDER BY n LIMIT 1""")
                .params(runKey, actionId).query(String.class).optional().map(Results::tree);
    }

    void apply(Action action, JsonNode result) {
        if (action.finished() || result == null || result.isNull()) {
            return;
        }
        String status = result.path("status").asText("");
        if (status.equals("REJECTED") || status.equals("REFUSED")) {
            actions.finish(action, Action.State.REJECTED, result.path("reason").asText(null), result);
            return;
        }
        recordFreeze(action, result);
        actions.finish(action, Action.State.DONE, null, result);
    }

    private void recordFreeze(Action action, JsonNode result) {
        JsonNode request = action.request();
        String runKey = action.ref().runKey();
        switch (action.type()) {
            case REQUEST_FREEZE -> saveFreeze(action, result.path("freeze_id").asText(null),
                    result.path("kind").asText(null));
            case CONFIRM_FREEZE -> db.sql("""
                            UPDATE freezes SET kind = 'PERMANENT', status = 'ACTIVE', basis = ?, ends_at = NULL
                            WHERE run_key = ? AND freeze_id = ?""")
                    .params(request.path("basis").asText(), runKey, request.path("freeze_id").asText())
                    .update();
            case RELEASE_FREEZE -> db.sql(
                            "UPDATE freezes SET status = 'RELEASED', ended_at = ? WHERE run_key = ? AND freeze_id = ?")
                    .params(answeredAt(action), runKey, request.path("freeze_id").asText())
                    .update();
            default -> {
            }
        }
    }

    void saveFreeze(Action action, String freezeId, String kind) {
        if (freezeId == null) {
            return;
        }
        JsonNode request = action.request();
        db.sql("""
                        INSERT INTO freezes (run_key, freeze_id, case_id, account_id, amount, kind, basis,
                                             status, frozen_at, renewed_at, refs)
                        VALUES (?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?, ?::jsonb)
                        ON CONFLICT (run_key, freeze_id)
                        DO UPDATE SET status = 'ACTIVE', kind = excluded.kind, basis = excluded.basis,
                            renewed_at = excluded.renewed_at, ended_at = NULL""")
                .params(action.ref().runKey(), freezeId, action.ref().caseId(),
                        request.path("account_id").asText(), request.path("amount").asLong(), kind,
                        request.path("basis").asText(null), answeredAt(action), answeredAt(action), refs(request))
                .update();
    }

    /** The result is true from ready_at on, also when its event reaches us later. */
    private OffsetDateTime answeredAt(Action action) {
        return action.readyAt() != null ? action.readyAt() : runs.get(action.ref().runKey()).cityNow();
    }

    private static String refs(JsonNode request) {
        var refs = CityJson.MAPPER.createArrayNode();
        request.path("evidence").forEach(id -> {
            if (id.asText().startsWith("TX-")) {
                refs.add(id);
            }
        });
        return refs.toString();
    }

    private static JsonNode tree(String json) {
        try {
            return CityJson.MAPPER.readTree(json);
        } catch (IOException e) {
            throw new IllegalStateException("bad JSON in the inbox");
        }
    }
}
