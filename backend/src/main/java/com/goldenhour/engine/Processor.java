package com.goldenhour.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.CityClient;
import com.goldenhour.city.CityData;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Saves what one event says as facts, then runs the cases it touches. Safe to repeat. */
@Component
class Processor {
    private final Cases cases;
    private final ActionLog actions;
    private final Runs runs;
    private final CityClient city;
    private final CaseRunner runner;
    private final JdbcClient db;
    private final MessageIntake intake;
    private final RuleIntake ruleIntake;

    Processor(Cases cases, ActionLog actions, Runs runs, CityClient city, CaseRunner runner,
              JdbcClient db, MessageIntake intake, RuleIntake ruleIntake) {
        this.intake = intake;
        this.ruleIntake = ruleIntake;
        this.cases = cases;
        this.actions = actions;
        this.runs = runs;
        this.city = city;
        this.runner = runner;
        this.db = db;
    }

    void process(String runKey, String kind, JsonNode event) {
        switch (kind) {
            case "MESSAGE" -> run(intake.receive(runKey, event));
            case "ACTION_RESULT" -> actionResult(runKey, event);
            case "CALLER_UPDATE" -> run(cases.byMessage(runKey, event.path("message_id").asText()));
            case "TRANSFER_SEEN" -> run(cases.byActionId(runKey, event.path("action_id").asText()));
            case "FREEZE_LAPSED" -> freezeLapsed(runKey, event);
            case "RULE_CHANGE" -> ruleChange(runKey, event);
            case "RUN_STARTED" -> runAll(cases.open(runKey));
            default -> {
                // Banks connect from intake; unknown kinds are only kept.
            }
        }
    }

    private void actionResult(String runKey, JsonNode event) {
        String actionId = event.path("action_id").asText();
        Optional<CaseRef> ref = cases.byActionId(runKey, actionId);
        if (ref.isEmpty()) {
            ref = findByAsking(runKey, actionId);
        }
        ref.ifPresent(found -> {
            runner.applyResult(found, actionId, event.path("result"));
            runner.run(found);
        });
    }

    /** A result for an id we never got: the city says which case and type, and we match our open row. */
    private Optional<CaseRef> findByAsking(String runKey, String actionId) {
        CityData.Action theirs = city.getAction(runs.get(runKey).runId(), actionId);
        Optional<CaseRef> ref = cases.byCityCase(runKey, theirs.caseId());
        ref.ifPresent(found -> runner.adopt(found, theirs));
        return ref;
    }

    private void freezeLapsed(String runKey, JsonNode event) {
        String freezeId = event.path("freeze_id").asText();
        db.sql("""
                        UPDATE freezes SET status = 'LAPSED', ended_at = ?::timestamptz
                        WHERE run_key = ? AND freeze_id = ?""")
                .params(event.path("at").asText(null), runKey, freezeId).update();
        run(cases.byFreeze(runKey, freezeId));
    }

    private void ruleChange(String runKey, JsonNode event) {
        String withdrawn = event.path("withdrawn").asText();
        db.sql("""
                        INSERT INTO run_rules (run_key, bank, withdrawn, document) VALUES (?, ?, ?, ?::jsonb)
                        ON CONFLICT DO NOTHING""")
                .params(runKey, event.path("bank").asText(), withdrawn,
                        event.path("document").toString())
                .update();
        ruleIntake.read(runKey, withdrawn);
        event.path("freezes_under_review").forEach(freeze -> db.sql(
                        "UPDATE freezes SET status = 'UNDER_REVIEW' WHERE run_key = ? AND freeze_id = ? "
                                + "AND status IN ('STARTING', 'ACTIVE')")
                .params(runKey, freeze.asText()).update());
        runAll(cases.open(runKey));
    }

    private void run(Optional<CaseRef> ref) {
        ref.ifPresent(runner::run);
    }

    private void runAll(List<CaseRef> refs) {
        refs.forEach(runner::run);
    }
}
