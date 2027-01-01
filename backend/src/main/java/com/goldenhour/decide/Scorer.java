package com.goldenhour.decide;

import com.goldenhour.rules.CityTime;
import com.goldenhour.rules.RuleBook;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.LongSummaryStatistics;

/** Scores the holder of one account on the trail. */
final class Scorer {
    private static final String BUSINESS = "BUSINESS";
    private static final String AGENT = "AGENT";
    private static final String FAR_ABOVE_OWN = "Money in is far above the account's own earlier months, "
            + "and it was paid by an account we already hold responsible";

    /** Signs in the holder's own records. What the victim did or said is not among them. */
    private static final List<SignalKind> OWN_SIGNS = List.of(SignalKind.OTHER_VICTIM, SignalKind.PAID_BY_HIGH,
            SignalKind.FIRST_TIME_SENDERS, SignalKind.NEW_ACCOUNT);

    private final DecisionRules rules;
    private final RuleBook book;

    Scorer(DecisionRules rules, RuleBook book) {
        this.rules = rules;
        this.book = book;
    }

    Score score(Situation s) {
        List<SignalKind> found = new ArrayList<>();
        List<String> unsure = new ArrayList<>();
        // An agent pays out all day (DW-M02 part 3), so money leaving fast says nothing about one.
        boolean agent = realAgent(s);
        boolean fastExit = !agent && s.leftFast() > rules.fastExitShare() * s.received();
        boolean farAbove = farAboveUsual(s);

        add(found, fastExit, SignalKind.FAST_EXIT);
        add(found, s.otherVictim(), SignalKind.OTHER_VICTIM);
        boolean farAboveOwn = !farAbove && farAboveOwnPaidByHigh(s);
        add(found, farAbove || farAboveOwn, SignalKind.FAR_ABOVE_USUAL);
        add(found, s.paidByHigh(), SignalKind.PAID_BY_HIGH);
        if (s.hop() == 1) {
            aboutTheVictim(s, found, unsure);
        }
        add(found, s.firstTimeSenders() >= rules.firstTimeSenders() && !AGENT.equals(s.holder().type())
                && !BUSINESS.equals(s.holder().type()), SignalKind.FIRST_TIME_SENDERS);
        add(found, newAccount(s), SignalKind.NEW_ACCOUNT);
        add(found, fastExit && (freshSim(s) || s.phoneOnTrail()), SignalKind.SIM_OR_PHONE_WITH_FAST_EXIT);
        boolean steadyBusiness = !fastExit && steadyBusiness(s);
        add(found, steadyBusiness && !farAbove && !Boolean.FALSE.equals(s.ordinarySize()), SignalKind.STEADY_BUSINESS);
        if (steadyBusiness && s.ordinarySize() == null) {
            unsure.add("We could not see this business's earlier payments, so we cannot judge the payment's size");
        }
        add(found, agent, SignalKind.REAL_AGENT);
        add(found, s.regularPattern(), SignalKind.REGULAR_PATTERN);

        List<Signal> signals = found.stream().map(rules::signal)
                .map(signal -> farAboveOwn && signal.kind() == SignalKind.FAR_ABOVE_USUAL
                        ? new Signal(signal.kind(), signal.points(), FAR_ABOVE_OWN) : signal).toList();
        int points = signals.stream().mapToInt(Signal::points).sum();
        Level level = rules.level(points);
        // CN-03 part 3: a large sale alone must not freeze an honest shop.
        if (level == Level.HIGH && steadyBusiness && !s.otherVictim() && !found.contains(SignalKind.NEW_ACCOUNT)) {
            level = Level.MEDIUM;
            unsure.add("The points say High, but an established business that keeps the money counts as Medium");
        }
        return new Score(level, points, signals, unsure, level == Level.MEDIUM ? cannotWait(s, found) : null);
    }

    /**
     * City Notice 2 part 3: waiting can lose the money, and a freeze can be undone. So a Medium holder is frozen
     * before the money moves when the story fits a trick, nothing speaks for the holder, and the holder's own
     * records show a sign as well. The caller's word alone is never enough.
     */
    private String cannotWait(Situation s, List<SignalKind> found) {
        boolean speaksForHolder = steadyBusiness(s) || realAgent(s) || s.regularPattern()
                || !Boolean.FALSE.equals(s.paidByVictim());
        if (speaksForHolder || !Boolean.TRUE.equals(s.fitsTrick())) {
            return null;
        }
        if (timesOwnBestMonth(s)) {
            return "Money in is many times the account's own best earlier month";
        }
        return OWN_SIGNS.stream().filter(found::contains).map(SignalKind::text).findFirst().orElse(null);
    }

    /** These describe the first payment, so they say nothing about a holder further down the trail. */
    private static void aboutTheVictim(Situation s, List<SignalKind> found, List<String> unsure) {
        Boolean paid = s.dealing().paid();
        if (paid == null) {
            unsure.add("We could not see if the victim paid this account before");
        } else {
            found.add(paid ? SignalKind.PAID_BEFORE : SignalKind.NEVER_PAID_BEFORE);
            if (paid && !s.dealing().directionKnown()) {
                unsure.add("The two accounts dealt before, but we cannot see who paid whom");
            }
        }
        if (s.largestInMonths() == null) {
            unsure.add("We could not see the victim's earlier payments");
        }
        add(found, Boolean.TRUE.equals(s.largestInMonths()), SignalKind.LARGEST_IN_MONTHS);
        if (s.fitsTrick() == null) {
            unsure.add("The caller has not said how it happened");
        }
        add(found, Boolean.TRUE.equals(s.fitsTrick()), SignalKind.STORY_FITS_TRICK);
    }

    private static void add(List<SignalKind> found, boolean present, SignalKind kind) {
        if (present) {
            found.add(kind);
        }
    }

    private boolean farAboveUsual(Situation s) {
        List<Holder.Month> earlier = earlier(s);
        long in = s.holder().in(CityTime.month(s.now()));
        long best = earlier.stream().mapToLong(Holder.Month::in).max().orElse(0);
        boolean aboveRange = book.usual(s.holder().bank(), s.holder().type(), s.toUniversity(), s.now())
                .map(u -> in > u.monthlyIn() * rules.farAboveRange())
                .orElse(!earlier.isEmpty());
        return aboveRange && in > best * rules.farAboveOwnMonths();
    }

    /**
     * Inside the bank's usual range this counts only for a holder paid by a High account. Never on hop 1, where a
     * liar could use it to freeze an honest seller.
     */
    private boolean farAboveOwnPaidByHigh(Situation s) {
        return s.hop() >= 2 && s.paidByHigh() && timesOwnBestMonth(s);
    }

    private boolean timesOwnBestMonth(Situation s) {
        List<Holder.Month> earlier = earlier(s);
        long in = s.holder().in(CityTime.month(s.now()));
        long best = earlier.stream().mapToLong(Holder.Month::in).max().orElse(0);
        return !earlier.isEmpty() && in >= best * rules.farAboveOwnPaidByHigh();
    }

    private boolean steadyBusiness(Situation s) {
        List<Holder.Month> earlier = earlier(s);
        LongSummaryStatistics in = earlier.stream().mapToLong(Holder.Month::in).summaryStatistics();
        return BUSINESS.equals(s.holder().type()) && earlier.size() >= rules.steadyMonths()
                && in.getMin() > 0 && in.getMax() <= in.getMin() * rules.steadySpread();
    }

    private boolean realAgent(Situation s) {
        List<Holder.Month> earlier = earlier(s);
        long in = earlier.stream().mapToLong(Holder.Month::in).sum();
        long out = earlier.stream().mapToLong(Holder.Month::out).sum();
        return AGENT.equals(s.holder().type()) && earlier.size() >= rules.steadyMonths()
                && earlier.stream().allMatch(m -> m.in() > 0 && m.out() > 0)
                && Math.abs(in - out) <= in * rules.agentCommission();
    }

    private boolean newAccount(Situation s) {
        boolean young = s.holder().opened().isAfter(CityTime.date(s.now()).minusDays(rules.newAccountDays()));
        return young || earlier(s).stream().mapToInt(Holder.Month::count).sum() < rules.littleHistory();
    }

    private boolean freshSim(Situation s) {
        return s.holder().simChangedWithin(Duration.ofHours(rules.simHours()), s.now());
    }

    private static List<Holder.Month> earlier(Situation s) {
        return s.holder().before(CityTime.month(s.now()));
    }
}
