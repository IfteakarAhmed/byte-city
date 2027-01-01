package com.goldenhour.decide;

import java.time.Duration;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** decision.yml. Each value is explained there. */
@ConfigurationProperties("decision")
public record DecisionRules(
        int high, int medium, Map<SignalKind, Integer> points,
        int fastExitMinutes, double fastExitShare,
        double farAboveRange, double farAboveOwnMonths, double farAboveOwnPaidByHigh,
        int steadyMonths, double steadySpread, double agentCommission,
        int firstTimeSenders, int nightHours, int newAccountDays, int littleHistory, int simHours,
        int regularMonths, double amountTolerance, int timeToleranceMinutes, double followShare,
        boolean honestShopKeepsStolenPayment) {

    public DecisionRules {
        Set<SignalKind> missing = EnumSet.allOf(SignalKind.class);
        missing.removeAll(points.keySet());
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("decision.yml has no points for " + missing);
        }
    }

    Signal signal(SignalKind kind) {
        return new Signal(kind, points.get(kind), kind.text());
    }

    Level level(int score) {
        return score >= high ? Level.HIGH : score >= medium ? Level.MEDIUM : Level.LOW;
    }

    Duration fastExit() {
        return Duration.ofMinutes(fastExitMinutes);
    }

    boolean closeTo(long a, long b) {
        return Math.abs(a - b) <= amountTolerance * Math.max(a, b);
    }
}
