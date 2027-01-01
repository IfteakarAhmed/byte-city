package com.goldenhour.casework;

import com.goldenhour.city.ActionType;
import com.goldenhour.decide.Ask;
import com.goldenhour.decide.Outcome;
import com.goldenhour.decide.TheftCase;
import com.goldenhour.engine.Action;
import com.goldenhour.explain.Language;
import com.goldenhour.rules.RuleBook;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Everything one evaluation knows. unreachable are accounts we could not read this time. answered are the
 * questions the caller settled. duplicateOf: an earlier case of this run already has the same transfer.
 */
record Facts(TheftCase theft, Outcome outcome, RuleBook book, List<Action> actions, List<OwnFreeze> freezes,
             Set<Ask> answered, Set<String> unreachable, List<String> unreadRules, Long duplicateOf,
             String firstMessage, OffsetDateTime endsAt, Language language, List<String> doubts,
             List<String> others, boolean filesWaiting, Map<String, String> owners) {

    /** firstMessage is whom we ask. others are messages from people who do not own the money. */
    Facts(TheftCase theft, Outcome outcome, RuleBook book, List<Action> actions, List<OwnFreeze> freezes,
          Set<Ask> answered, Set<String> unreachable, List<String> unreadRules, Long duplicateOf, String firstMessage,
          OffsetDateTime endsAt) {
        this(theft, outcome, book, actions, freezes, answered, unreachable, unreadRules, duplicateOf, firstMessage,
                endsAt, Language.ENGLISH, List.of(), List.of(), false, Map.of());
    }

    /** Amounts and account details are only for a case where every caller owns the money. */
    boolean tellDetails() {
        return theft.ownerConfirmed() && others.isEmpty();
    }

    OffsetDateTime now() {
        return theft.now();
    }

    long minutesLeft() {
        return Duration.between(now(), endsAt).toMinutes();
    }

    long loss() {
        return outcome.trace().loss();
    }

    /** Requests of one type about one account or freeze, oldest first. */
    Stream<Action> requests(ActionType type, String field, String id) {
        return actions.stream().filter(a -> a.type() == type && a.request().path(field).asText().equals(id));
    }

    boolean waitingFor(ActionType type, String field, String id) {
        return requests(type, field, id).anyMatch(Action::open);
    }
}
