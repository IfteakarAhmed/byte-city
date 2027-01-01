package com.goldenhour.casework;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.ActionType;
import com.goldenhour.city.CityJson;
import com.goldenhour.city.NewAction;
import com.goldenhour.decide.Ask;
import com.goldenhour.decide.Decision;
import com.goldenhour.decide.FreezeState;
import com.goldenhour.engine.Action;
import com.goldenhour.engine.Intent;
import com.goldenhour.rules.EvidenceKind;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Turns decisions into the requests that are still missing. Pure: the same facts give the same requests. */
final class Planner {
    private static final String NIGHT = "NIGHT";
    private static final int SHORTEST_WATCH = 5;

    private final WorkProperties work;
    private final Facts f;
    private final List<Intent> intents = new ArrayList<>();

    private Planner(WorkProperties work, Facts facts) {
        this.work = work;
        this.f = facts;
    }

    static List<Intent> plan(WorkProperties work, Facts facts, List<Decision> decisions) {
        Planner planner = new Planner(work, facts);
        // Nothing waits for a look-up here, so all of these go out together in the first second.
        planner.ask(decisions);
        for (Decision d : decisions) {
            switch (d.action()) {
                case FREEZE -> {
                    planner.escalate(d);
                    planner.freeze(d);
                    planner.watch(d.accountId());
                }
                case WATCH -> {
                    planner.escalate(d);
                    planner.watch(d.accountId());
                }
                case KEEP -> planner.watchUntilFrozen(d.accountId());
                case CONFIRM -> planner.confirm(d);
                case RENEW -> planner.renew(d);
                case RELEASE -> planner.release(d);
                case PROTECT, NOTHING_LEFT, ASK, REJECT, REFUSE_RELEASE -> {
                }
            }
        }
        return planner.intents;
    }

    private void ask(List<Decision> decisions) {
        Set<Ask> wanted = new LinkedHashSet<>();
        if (!f.theft().thefts().isEmpty() && decisions.stream().noneMatch(d -> d.action() == Decision.Action.REJECT)) {
            wanted.add(Ask.HOW_IT_HAPPENED);
            boolean haveOne = f.theft().evidence().stream().anyMatch(e -> e.kind() == EvidenceKind.POLICE_REPORT);
            f.book().policeReportOver(f.now()).filter(limit -> f.loss() > limit && !haveOne)
                    .ifPresent(limit -> wanted.add(Ask.POLICE_REPORT));
        }
        decisions.forEach(d -> wanted.addAll(d.ask()));
        f.actions().stream().filter(a -> a.state() == Action.State.REJECTED).forEach(a -> {
            if ("POLICE_REPORT_REQUIRED".equals(a.reason())) {
                wanted.add(Ask.POLICE_REPORT);
            }
        });
        if (f.minutesLeft() <= work.askTakes()) {
            return;
        }
        wanted.forEach(info -> add("ASK:" + info, new NewAction.AskCaller(info.name(), f.firstMessage())));
    }

    private void watch(String account) {
        boolean watching = f.requests(ActionType.WATCH_ACCOUNT, "account_id", account)
                .anyMatch(a -> a.open() || endsLater(a.result()));
        long refused = count(ActionType.WATCH_ACCOUNT, "account_id", account, Action.State.REJECTED);
        if (!watching && refused < 2 && f.minutesLeft() >= SHORTEST_WATCH) {
            int minutes = (int) Math.min(work.watchMinutes(), f.minutesLeft());
            add("WATCH:" + account + ":" + next(ActionType.WATCH_ACCOUNT, "account_id", account),
                    new NewAction.WatchAccount(account, minutes));
        }
    }

    private boolean endsLater(JsonNode watch) {
        String endsAt = watch == null ? "" : watch.path("ends_at").asText("");
        return !endsAt.isEmpty() && OffsetDateTime.parse(endsAt).isAfter(f.now());
    }

    /** Until the bank has answered, the money can still leave. */
    private void watchUntilFrozen(String account) {
        boolean onItsWay = f.freezes().stream().map(OwnFreeze::state).anyMatch(s -> s.accountId().equals(account)
                && (s.status() == FreezeState.Status.REQUESTED || s.status() == FreezeState.Status.STARTING));
        if (onItsWay) {
            watch(account);
        }
    }

    /** An approval takes 8 minutes, so we ask for it before we are sure. */
    private void escalate(Decision d) {
        boolean overTheLimit = f.requests(ActionType.REQUEST_FREEZE, "account_id", d.accountId())
                .anyMatch(a -> "OVER_LIMIT".equals(a.reason()));
        boolean needed = overTheLimit || approvalOver(d).filter(limit -> d.amount() > limit).isPresent();
        boolean asked = f.requests(ActionType.ESCALATE, "account_id", d.accountId())
                .anyMatch(a -> a.request().path("amount").asLong() >= d.amount());
        if (needed && !asked && f.minutesLeft() > work.freezeTakes() + work.spare()) {
            add("ESCALATE:" + d.accountId() + ":" + next(ActionType.ESCALATE, "account_id", d.accountId()),
                    new NewAction.Escalate(d.accountId(), d.amount(), d.evidence()));
        }
    }

    private Optional<Long> approvalOver(Decision d) {
        return f.outcome().trace().place(d.accountId()).flatMap(p -> f.book().approvalOver(p.bank(), f.now()));
    }

    private void freeze(Decision d) {
        List<Long> amounts = d.requests();
        if (d.missing().equals(List.of(EvidenceKind.APPROVAL)) && refusedApproval(d.accountId())) {
            // Up to the limit the desk may freeze on its own authority.
            amounts = List.of(approvalOver(d).orElse(0L));
        } else if (!d.ready()) {
            return;
        }
        if (f.minutesLeft() < work.freezeTakes() + work.spare()) {
            return;
        }
        List<Action> refused = refused(ActionType.REQUEST_FREEZE, "account_id", d.accountId());
        int next = next(ActionType.REQUEST_FREEZE, "account_id", d.accountId());
        for (long amount : amounts) {
            String channel = channelAfter(refused, d.channel());
            NewAction request = new NewAction.RequestFreeze(d.accountId(), amount, d.documentId(), d.evidence(), channel);
            if (amount > 0 && Retry.worthAsking(refused, json(request))) {
                add("FREEZE:" + d.accountId() + ":" + next++, request);
            }
        }
    }

    private boolean refusedApproval(String account) {
        return count(ActionType.ESCALATE, "account_id", account, Action.State.REJECTED) > 0
                && !f.waitingFor(ActionType.ESCALATE, "account_id", account);
    }

    /** Near the edge of the night our clock and the bank's can differ, so after a refusal we use the other one. */
    private static String channelAfter(List<Action> refused, String channel) {
        if (refused.isEmpty() || !"WRONG_CHANNEL".equals(refused.getLast().reason())) {
            return channel;
        }
        return refused.getLast().request().hasNonNull("channel") ? null : NIGHT;
    }

    private void confirm(Decision d) {
        NewAction request = new NewAction.ConfirmFreeze(d.freezeId(), d.documentId(), d.evidence());
        // A refusal tells us more about a rule we have not read than our own list of what is missing.
        boolean complete = d.ready() || d.missing().equals(List.of(EvidenceKind.APPROVAL));
        if (complete && d.documentId() != null && f.minutesLeft() >= work.confirmTakes()
                && Retry.worthAsking(refused(ActionType.CONFIRM_FREEZE, "freeze_id", d.freezeId()), json(request))) {
            add("CONFIRM:" + d.freezeId() + ":" + next(ActionType.CONFIRM_FREEZE, "freeze_id", d.freezeId()), request);
        }
    }

    private void renew(Decision d) {
        boolean asked = f.actions().stream()
                .anyMatch(a -> a.intentKey().startsWith("RENEW:" + d.freezeId() + ":") && a.open());
        NewAction request = new NewAction.RequestFreeze(d.accountId(), d.amount(), d.documentId(), d.evidence(),
                d.channel());
        List<Action> refused = refused(ActionType.REQUEST_FREEZE, "account_id", d.accountId());
        if (!asked && d.ready() && d.documentId() != null && f.minutesLeft() > work.freezeTakes()
                && Retry.worthAsking(refused, json(request))) {
            long n = f.actions().stream().filter(a -> a.intentKey().startsWith("RENEW:" + d.freezeId() + ":")).count();
            add("RENEW:" + d.freezeId() + ":" + (n + 1), request);
        }
    }

    private void release(Decision d) {
        NewAction request = new NewAction.ReleaseFreeze(d.freezeId(), d.reason(), d.evidence());
        if (d.ready() && !f.waitingFor(ActionType.RELEASE_FREEZE, "freeze_id", d.freezeId())
                && f.minutesLeft() >= work.releaseTakes()
                && Retry.worthAsking(refused(ActionType.RELEASE_FREEZE, "freeze_id", d.freezeId()), json(request))) {
            add("RELEASE:" + d.freezeId() + ":" + next(ActionType.RELEASE_FREEZE, "freeze_id", d.freezeId()), request);
        }
    }

    private void add(String key, NewAction action) {
        if (f.actions().stream().noneMatch(a -> a.intentKey().equals(key))) {
            intents.add(new Intent(key, action));
        }
    }

    /** Refusals since the last time the bank said yes. */
    private List<Action> refused(ActionType type, String field, String id) {
        List<Action> refused = new ArrayList<>();
        f.requests(type, field, id).forEach(a -> {
            if (a.state() == Action.State.DONE) {
                refused.clear();
            } else if (a.state() == Action.State.REJECTED) {
                refused.add(a);
            }
        });
        return refused;
    }

    private long count(ActionType type, String field, String id, Action.State state) {
        return f.requests(type, field, id).filter(a -> a.state() == state).count();
    }

    private int next(ActionType type, String field, String id) {
        return (int) f.requests(type, field, id).count() + 1;
    }

    private static JsonNode json(NewAction action) {
        return CityJson.MAPPER.valueToTree(action);
    }

    /** When to look at the case again even if no event comes. */
    static List<OffsetDateTime> wakeUps(WorkProperties work, Facts f) {
        List<OffsetDateTime> times = new ArrayList<>();
        // Every minute of the closing time, in case the city does not answer the first attempt.
        for (int left = work.closeBefore(); left >= work.lastClose(); left--) {
            times.add(f.endsAt().minusMinutes(left));
        }
        f.freezes().stream().filter(o -> o.endsAt() != null && o.holds())
                .forEach(o -> times.add(o.endsAt().minusMinutes(work.renewBefore())));
        f.actions().stream().filter(a -> a.type() == ActionType.WATCH_ACCOUNT && a.result() != null)
                .map(a -> a.result().path("ends_at").asText("")).filter(t -> !t.isEmpty())
                .forEach(t -> times.add(OffsetDateTime.parse(t)));
        if (f.filesWaiting() || !f.unreachable().isEmpty() || f.freezes().stream().anyMatch(o -> o.state().status() == FreezeState.Status.STARTING)) {
            times.add(f.now().plusMinutes(1));
        }
        return times.stream().filter(t -> t.isAfter(f.now())).distinct().toList();
    }
}
