package com.goldenhour.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.ActionType;
import com.goldenhour.city.CityClient;
import com.goldenhour.city.CityData;
import com.goldenhour.city.CityException;
import com.goldenhour.city.NewAction;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Finds out what happened to an UNKNOWN action: look for it among the case's actions, then (freezes
 * only) among the account's freezes and the banks' received requests. Not found: send again, same key. Received but
 * not answered: look once a city minute, because the city sends no result event for a request whose answer got lost.
 */
@Component
class Recovery {
    private static final Logger log = LoggerFactory.getLogger(Recovery.class);
    // Our city clock is an estimate, so start times are compared loosely.
    private static final Duration CLOCK_SLACK = Duration.ofMinutes(3);
    // City time. A bank usually answers a freeze request in 6 minutes. A refusal shows only in the list of requests.
    private static final Duration ANSWER_EXPECTED = Duration.ofMinutes(7);
    private static final Duration LIST_AGAIN = Duration.ofMinutes(4);

    private final CityClient city;
    private final ActionLog actions;
    private final Results results;
    private final Cases cases;
    private final JdbcClient db;
    private final EngineProperties settings;

    Recovery(CityClient city, ActionLog actions, Results results, Cases cases, JdbcClient db,
             EngineProperties settings) {
        this.city = city;
        this.actions = actions;
        this.results = results;
        this.cases = cases;
        this.db = db;
        this.settings = settings;
    }

    void recover(Run run, CaseRef ref) {
        for (Action action : actions.due(ref, Action.State.UNKNOWN)) {
            try {
                recover(run, cases.get(ref), action);
            } catch (CityException e) {
                log.warn("run {} action row {}: cannot check yet, {}", run.runKey(), action.id(), e.code());
                actions.checkLater(action, settings.unknownDelay());
            }
        }
    }

    private void recover(Run run, CaseFile file, Action action) {
        // Without a city case the request cannot have reached anyone.
        if (file.cityCaseId() == null) {
            actions.resend(action);
            return;
        }
        if (adoptFromRun(run, file, action)) {
            return;
        }
        if (action.type() == ActionType.REQUEST_FREEZE) {
            checkFreeze(run, action);
        } else {
            actions.resend(action);
        }
    }

    // Adopts only a clear match. With two candidates, resending with the same key is exact.
    private boolean adoptFromRun(Run run, CaseFile file, Action action) {
        long sameTypeOpen = actions.ofCase(action.ref()).stream()
                .filter(a -> a.type() == action.type() && a.actionId() == null && !a.finished())
                .count();
        List<CityData.Action> found = city.getRun(run.runId()).cases().stream()
                .filter(c -> c.caseId().equals(file.cityCaseId()))
                .flatMap(c -> c.actionIds().stream())
                .filter(id -> actions.byActionId(run.runKey(), id).isEmpty())
                .map(id -> city.getAction(run.runId(), id))
                .filter(a -> a.type() == action.type() && startedAround(a.startedAt(), action.citySentAt()))
                .toList();
        if (sameTypeOpen != 1 || found.size() != 1) {
            return false;
        }
        CityData.Action theirs = found.get(0);
        Action adopted = actions.accepted(action, theirs.actionId(), theirs.readyAt());
        results.apply(adopted, theirs.result());
        results.settle(actions.byActionId(run.runKey(), theirs.actionId()).orElseThrow());
        return true;
    }

    private void checkFreeze(Run run, Action action) {
        JsonNode request = action.request();
        String account = request.path("account_id").asText();
        long amount = request.path("amount").asLong();
        String basis = request.path("basis").asText();

        var unclaimed = city.account(run.runId(), account).visibleFreezes().stream()
                .filter(f -> f.amount() == amount && Objects.equals(f.basis(), basis))
                .filter(f -> !knownFreeze(run.runKey(), f.freezeId()))
                .findFirst();
        if (unclaimed.isPresent()) {
            results.saveFreeze(action, unclaimed.get().freezeId(), unclaimed.get().kind());
            actions.finish(action, Action.State.DONE, null, null);
            return;
        }

        var check = actions.checkOf(action.id());
        if (check.isEmpty()) {
            actions.planCheck(action.ref(),
                    new Intent("LIST:" + action.intentKey(), new NewAction.ListRequests()), action.id());
            actions.checkLater(action, settings.unknownDelay());
        } else if (check.get().state() == Action.State.DONE) {
            if (answerIsLate(run, action, check.get())) {
                listAgain(action);
            } else {
                readRequests(run, action, check.get().result(), account, amount, basis);
            }
        } else if (check.get().state() == Action.State.REJECTED && !action.receivedByBank()) {
            actions.resend(action);
        } else {
            actions.checkLater(action, settings.unknownDelay());
        }
    }

    /** The bank had it, but by now it should have answered, and our list is from before that. */
    private static boolean answerIsLate(Run run, Action action, Action list) {
        OffsetDateTime now = run.cityNow();
        return action.receivedByBank() && action.citySentAt() != null && list.citySentAt() != null
                && now.isAfter(action.citySentAt().plus(ANSWER_EXPECTED)) && now.isAfter(list.citySentAt().plus(LIST_AGAIN));
    }

    private void listAgain(Action action) {
        long lists = actions.ofCase(action.ref()).stream()
                .filter(a -> Objects.equals(a.checksAction(), action.id())).count();
        actions.planCheck(action.ref(), new Intent("LIST:" + action.intentKey() + ":" + (lists + 1),
                new NewAction.ListRequests()), action.id());
        actions.checkLater(action, settings.unknownDelay());
    }

    private Duration cityMinute(Run run) {
        Duration minute = Duration.ofSeconds(run.secondsPerMinute());
        return minute.compareTo(settings.unknownDelay()) > 0 ? minute : settings.unknownDelay();
    }

    private void readRequests(Run run, Action action, JsonNode listed, String account, long amount, String basis) {
        for (JsonNode sent : listed.path("requests")) {
            boolean same = sent.path("account_id").asText().equals(account)
                    && sent.path("amount").asLong() == amount
                    && sent.path("basis").asText().equals(basis)
                    && sentSince(sent.path("sent_at").asText(""), action.citySentAt());
            if (!same) {
                continue;
            }
            switch (sent.path("status").asText()) {
                case "ACCEPTED" -> {
                    results.saveFreeze(action, sent.path("freeze_id").asText(null), sent.path("kind").asText(null));
                    actions.finish(action, Action.State.DONE, null, sent);
                }
                case "REJECTED" ->
                        actions.finish(action, Action.State.REJECTED, sent.path("reason").asText(null), sent);
                default -> actions.confirmedReceived(action, cityMinute(run));
            }
            return;
        }
        actions.resend(action);
    }

    private boolean knownFreeze(String runKey, String freezeId) {
        return db.sql("SELECT EXISTS (SELECT 1 FROM freezes WHERE run_key = ? AND freeze_id = ?)")
                .params(runKey, freezeId).query(Boolean.class).single();
    }

    private static boolean startedAround(OffsetDateTime theirs, OffsetDateTime ours) {
        return ours == null || theirs == null || Duration.between(ours, theirs).abs().compareTo(CLOCK_SLACK) <= 0;
    }

    private static boolean sentSince(String theirs, OffsetDateTime ours) {
        return ours == null || theirs.isEmpty() || !OffsetDateTime.parse(theirs).isBefore(ours.minus(CLOCK_SLACK));
    }
}
