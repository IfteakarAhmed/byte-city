package com.goldenhour.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.CityData;
import com.goldenhour.city.CityException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.springframework.stereotype.Component;

/** The one way a case moves: recover, evaluate, save, send. One runner per case at a time. */
@Component
public class CaseRunner {
    private final DataSource dataSource;
    private final Cases cases;
    private final Runs runs;
    private final ActionLog actions;
    private final Results results;
    private final Recovery recovery;
    private final Sender sender;
    private final CaseEvaluator evaluator;

    CaseRunner(DataSource dataSource, Cases cases, Runs runs, ActionLog actions, Results results, Recovery recovery,
               Sender sender, CaseEvaluator evaluator) {
        this.dataSource = dataSource;
        this.cases = cases;
        this.runs = runs;
        this.actions = actions;
        this.results = results;
        this.recovery = recovery;
        this.sender = sender;
        this.evaluator = evaluator;
    }

    public void run(CaseRef ref) {
        locked(ref, () -> runLocked(ref));
    }

    /** Waits for any send in progress, then saves what the result says. */
    void applyResult(CaseRef ref, String actionId, JsonNode result) {
        locked(ref, () -> actions.byActionId(ref.runKey(), actionId)
                .ifPresent(action -> results.apply(action, result)));
    }

    /** Takes in an action the city reports for this case, if exactly one of our open rows can be it. */
    void adopt(CaseRef ref, CityData.Action theirs) {
        locked(ref, () -> {
            if (actions.byActionId(ref.runKey(), theirs.actionId()).isPresent()) {
                return;
            }
            var open = actions.ofCase(ref).stream()
                    .filter(a -> a.type() == theirs.type() && a.actionId() == null && !a.finished()
                            && a.state() != Action.State.PLANNED)
                    .toList();
            if (open.size() == 1) {
                actions.accepted(open.get(0), theirs.actionId(), theirs.readyAt());
            }
        });
    }

    private void locked(CaseRef ref, Runnable work) {
        // The lock lives on its own connection; the work commits step by step on others.
        try (Connection lock = dataSource.getConnection()) {
            advisory(lock, "SELECT pg_advisory_lock(hashtext(?), ?)", ref);
            try {
                work.run();
            } finally {
                advisory(lock, "SELECT pg_advisory_unlock(hashtext(?), ?)", ref);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("cannot lock case " + ref.caseId(), e);
        }
    }

    private void runLocked(CaseRef ref) {
        Run run = runs.get(ref.runKey());
        if (run.ended() || !runs.isCurrent(run) || cases.get(ref).closed()) {
            return;
        }
        actions.markAbandoned(ref);
        recovery.recover(run, ref);
        try {
            Plan plan = evaluator.evaluate(ref);
            plan.actions().forEach(intent -> actions.plan(ref, intent));
            plan.notes().forEach(note -> cases.planReply(ref, note));
            sender.sendDue(run, ref);
            sender.sendReplies(run, ref);
            sender.shareMessages(run, ref);
            plan.closing().ifPresent(closing -> sender.close(run, ref, closing));
            cases.markEvaluated(ref);
        } catch (CityException e) {
            // One bank may be down. What we already decided must still go out to the others.
            sender.sendDue(run, ref);
            throw e;
        } finally {
            evaluator.record(ref);
        }
    }

    private static void advisory(Connection connection, String sql, CaseRef ref) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, ref.runKey());
            statement.setInt(2, Math.toIntExact(ref.caseId()));
            statement.execute();
        }
    }
}
