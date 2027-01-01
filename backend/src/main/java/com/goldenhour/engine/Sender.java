package com.goldenhour.engine;

import com.goldenhour.city.CityClient;
import com.goldenhour.city.CityData;
import com.goldenhour.city.CityException;
import com.goldenhour.city.ErrorCode;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Sends the planned actions of one case. Opens the city case first if there is none. */
@Component
class Sender {
    private static final Logger log = LoggerFactory.getLogger(Sender.class);
    private static final Duration LONGEST_DELAY = Duration.ofSeconds(15);

    private final CityClient city;
    private final ActionLog actions;
    private final Results results;
    private final Cases cases;
    private final EngineProperties settings;

    Sender(CityClient city, ActionLog actions, Results results, Cases cases, EngineProperties settings) {
        this.city = city;
        this.actions = actions;
        this.results = results;
        this.cases = cases;
        this.settings = settings;
    }

    void sendDue(Run run, CaseRef ref) {
        var due = actions.due(ref, Action.State.PLANNED);
        if (due.isEmpty()) {
            return;
        }
        String cityCaseId;
        try {
            cityCaseId = cityCase(run, ref);
        } catch (CityException e) {
            log.warn("run {} case {}: cannot open it yet, {}", run.runKey(), ref.caseId(), e.code());
            due.forEach(action -> actions.notDone(action, backoff(action)));
            return;
        }
        if (cityCaseId != null) {
            due.forEach(action -> send(run, cityCaseId, action));
        }
    }

    /** A message that joined a case the city already knows is added to it, even when nothing else is due. */
    void shareMessages(Run run, CaseRef ref) {
        String cityCaseId = cases.get(ref).cityCaseId();
        if (cityCaseId != null) {
            addNewMessages(run, ref, cityCaseId);
        }
    }

    /** A reply has no idempotency key. Telling a caller twice is better than never, so it is sent again. */
    void sendReplies(Run run, CaseRef ref) {
        for (Cases.Reply reply : cases.repliesToSend(ref)) {
            try {
                city.reply(run.runId(), reply.messageId(), reply.text());
                cases.finishReply(reply, "DONE", run.cityNow());
            } catch (CityException e) {
                log.warn("run {} reply row {}: {}", run.runKey(), reply.id(), e.code());
                if (!e.uncertain() && !retryLater(e.code())) {
                    cases.finishReply(reply, "REJECTED", run.cityNow());
                }
            }
        }
    }

    /** Closing twice is refused by the city, so a lost answer is settled by asking again. */
    void close(Run run, CaseRef ref, Plan.Closing closing) {
        cases.saveClosing(ref, closing);
        try {
            city.closeCase(run.runId(), cityCase(run, ref), closing.outcome(), closing.messageToCaller(),
                    closing.reportToBank(), closing.evidence());
        } catch (CityException e) {
            if (e.code() != ErrorCode.CASE_CLOSED) {
                throw e;
            }
        }
        cases.markClosed(ref, run.cityNow());
    }

    private void send(Run run, String cityCaseId, Action action) {
        actions.sending(action, run.cityNow());
        try {
            CityData.Started started = city.startAction(run.runId(), cityCaseId, action.idempotencyKey(),
                    action.request());
            results.settle(actions.accepted(action, started.actionId(), started.readyAt()));
        } catch (CityException e) {
            log.warn("run {} action row {} ({}): {}", run.runKey(), action.id(), action.type(), e.code());
            failed(action, e);
        }
    }

    private void failed(Action action, CityException e) {
        if (e.uncertain()) {
            actions.unknown(action, settings.unknownDelay());
            return;
        }
        if (retryLater(e.code())) {
            actions.notDone(action, backoff(action));
        } else {
            actions.finish(action, Action.State.REJECTED, e.code().name(), null);
        }
    }

    static boolean retryLater(ErrorCode code) {
        return code == ErrorCode.BANK_UNAVAILABLE || code == ErrorCode.SLOW_DOWN
                || code == ErrorCode.RUN_NOT_STARTED || code == ErrorCode.WRONG_KEY;
    }

    private String cityCase(Run run, CaseRef ref) {
        String id = cases.get(ref).cityCaseId();
        if (id == null) {
            var messages = cases.messages(ref, false);
            if (messages.isEmpty()) {
                return null;
            }
            try {
                id = city.openCase(run.runId(), messages).caseId();
                messages.forEach(message -> cases.markInCity(ref, message));
            } catch (CityException e) {
                if (e.code() != ErrorCode.MESSAGE_IN_CASE || e.caseId() == null) {
                    throw e;
                }
                id = e.caseId();
            }
            cases.setCityCase(ref, id);
        }
        addNewMessages(run, ref, id);
        return id;
    }

    private void addNewMessages(Run run, CaseRef ref, String cityCaseId) {
        for (String message : cases.messages(ref, true)) {
            try {
                city.addMessage(run.runId(), cityCaseId, message);
            } catch (CityException e) {
                if (e.code() != ErrorCode.MESSAGE_IN_CASE && e.code() != ErrorCode.CASE_CLOSED) {
                    throw e;
                }
            }
            cases.markInCity(ref, message);
        }
    }

    private Duration backoff(Action action) {
        Duration delay = settings.unknownDelay().multipliedBy(1L << Math.min(action.attempts(), 5));
        return delay.compareTo(LONGEST_DELAY) < 0 ? delay : LONGEST_DELAY;
    }
}
