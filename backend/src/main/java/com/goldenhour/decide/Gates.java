package com.goldenhour.decide;

import com.goldenhour.trace.Theft;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Gates 1 to 3: the transfer exists, it is a theft, and the caller's facts match the records. */
final class Gates {

    record Result(Optional<Decision> stop, List<String> unsure) {
    }

    private final DecisionRules rules;

    Gates(DecisionRules rules) {
        this.rules = rules;
    }

    Result check(TheftCase c) {
        switch (c.story().kind()) {
            case WRONG_NUMBER -> {
                return stop(Decision.Action.REJECT, "A transfer to a wrong number is not a theft", List.of());
            }
            case DISPUTE -> {
                return stop(Decision.Action.REJECT, "A quarrel over goods or services is not a theft", List.of());
            }
            case UNCLEAR -> {
                return stop(Decision.Action.ASK, "We do not know yet if this is a theft", List.of(Ask.HOW_IT_HAPPENED));
            }
            case THEFT -> {
            }
        }
        if (c.thefts().isEmpty()) {
            return stop(Decision.Action.ASK, "We found no such transfer in the bank records",
                    List.of(Ask.TRANSACTION_ID, Ask.AMOUNT_AND_TIME));
        }
        return compare(c.claim(), c.thefts());
    }

    /** One wrong detail is a small mistake. The wrong sender, or two wrong details, is another story. */
    private Result compare(Claim claim, List<Theft> thefts) {
        if (claim.fromAccount() != null && thefts.stream().noneMatch(t -> t.fromAccount().equals(claim.fromAccount()))) {
            return stop(Decision.Action.ASK, "The transfer did not leave the account the caller named",
                    List.of(Ask.TRANSACTION_ID));
        }
        List<String> wrong = new ArrayList<>();
        long loss = thefts.stream().mapToLong(Theft::amount).sum();
        if (claim.amount() != null && !rules.closeTo(claim.amount(), loss)) {
            wrong.add("The caller said " + claim.amount() + " Tk, the records show " + loss + " Tk");
        }
        if (claim.toAccount() != null && thefts.stream().noneMatch(t -> t.toAccount().equals(claim.toAccount()))) {
            wrong.add("The caller named another receiver than the records");
        }
        Duration tolerance = Duration.ofMinutes(rules.timeToleranceMinutes());
        if (claim.at() != null && thefts.stream()
                .noneMatch(t -> Duration.between(t.at(), claim.at()).abs().compareTo(tolerance) <= 0)) {
            wrong.add("The caller gave another time than the records");
        }
        return wrong.size() < 2 ? new Result(Optional.empty(), wrong)
                : stop(Decision.Action.ASK, String.join(". ", wrong), List.of(Ask.TRANSACTION_ID, Ask.RECIPIENT));
    }

    private static Result stop(Decision.Action action, String reason, List<Ask> ask) {
        return new Result(Optional.of(Decision.of(action, null, 0, reason).asking(ask)), List.of());
    }
}
