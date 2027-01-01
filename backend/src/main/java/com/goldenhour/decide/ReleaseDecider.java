package com.goldenhour.decide;

import com.goldenhour.decide.Decision.Action;
import com.goldenhour.rules.Evidence;
import com.goldenhour.rules.EvidenceKind;
import com.goldenhour.rules.RuleBook;
import com.goldenhour.rules.RuleChoice;
import com.goldenhour.rules.RuleQuery;
import com.goldenhour.rules.Usual;
import com.goldenhour.trace.Entry;
import com.goldenhour.trace.Hold;
import com.goldenhour.trace.Place;
import com.goldenhour.trace.Theft;
import com.goldenhour.trace.Tracer;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/** Decides a release request. Owning the account is never enough: a mule owns the account too. */
public final class ReleaseDecider {
    private final DecisionRules rules;
    private final History history;

    public ReleaseDecider(DecisionRules rules) {
        this.rules = rules;
        this.history = new History(rules);
    }

    public Decision decide(ReleaseCase c, RuleBook book) {
        List<String> doubts = doubtsAboutTheFreeze(c, book);
        Optional<Decision> stop = identity(c);
        if (stop.isPresent()) {
            return stop.get().unsureAbout(doubts);
        }
        Optional<Entry> payment = frozenPayment(c);
        if (payment.isEmpty()) {
            return refuse(c, "We could not find the payment that was frozen").unsureAbout(doubts);
        }
        if (payment.get().amount() != c.freeze().amount()) {
            doubts.add("The frozen amount differs from the payment we matched it to");
        }
        List<Evidence> evidence = evidence(c, payment.get());
        Score score = score(c, payment.get(), book);
        return judge(c, book, payment.get(), score, evidence).scored(score).with(evidence).unsureAbout(doubts);
    }

    private Decision judge(ReleaseCase c, RuleBook book, Entry payment, Score score, List<Evidence> evidence) {
        boolean shopOrAgent = score.has(SignalKind.STEADY_BUSINESS) || score.has(SignalKind.REAL_AGENT);
        boolean stolen = stolen(c, payment);
        if (stolen && !(rules.honestShopKeepsStolenPayment() && establishedShop(c, book, payment, score))) {
            return refuse(c, "The frozen payment is money from a reported theft, and the records do not show an "
                    + "established shop that was paid in its ordinary business");
        }
        if (score.level() != Level.LOW) {
            return refuse(c, "The account shows signs of fraud");
        }
        if (c.source() == null) {
            return Decision.of(Action.ASK, c.holder().accountId(), c.freeze().amount(),
                    "We need to hear where the money came from").asking(List.of(Ask.SOURCE_OF_MONEY));
        }
        Optional<String> disagreement = disagreement(c, book, payment, shopOrAgent);
        if (disagreement.isPresent()) {
            return refuse(c, disagreement.get());
        }
        RuleChoice choice = book.release(
                new RuleQuery(c.holder().bank(), c.freeze().amount(), c.now(), evidence, false));
        if (choice.blocked() != null) {
            return refuse(c, choice.blocked());
        }
        return Decision.of(Action.RELEASE, c.holder().accountId(), c.freeze().amount(),
                        stolen ? "The buyer's money was stolen, but an honest shop keeps what it was paid (CN-03 part 3)"
                                : "The caller's explanation agrees with the records, and the account looks honest")
                .lifting(c.freeze().freezeId()).under(choice)
                .asking(choice.missing().contains(EvidenceKind.STATEMENT) ? List.of(Ask.SOURCE_OF_MONEY) : List.of());
    }

    private static Decision refuse(ReleaseCase c, String reason) {
        return Decision.of(Action.REFUSE_RELEASE, c.holder().accountId(), c.freeze().amount(), reason)
                .lifting(c.freeze().freezeId());
    }

    /** City Notice 2: the owner, or a correct code together with correct recent activity. Empty when proven. */
    private Optional<Decision> identity(ReleaseCase c) {
        ReleaseCase.Caller caller = c.caller();
        if (c.holder().customerId() != null && c.holder().customerId().equals(caller.customerId())) {
            return Optional.empty();
        }
        if (c.holder().simChangedWithin(Duration.ofHours(rules.simHours()), c.now())) {
            return Optional.of(refuse(c, "The SIM was changed in the last " + rules.simHours()
                    + " hours, so a code does not prove who is calling"));
        }
        if (Boolean.FALSE.equals(caller.codeCorrect()) || Boolean.FALSE.equals(caller.activityCorrect())) {
            return Optional.of(refuse(c, "The caller could not prove that the account is theirs"));
        }
        List<Ask> open = new ArrayList<>();
        if (caller.codeCorrect() == null) {
            open.add(Ask.ONE_TIME_CODE);
        }
        if (caller.activityCorrect() == null) {
            open.add(Ask.RECENT_ACTIVITY);
        }
        return open.isEmpty() ? Optional.empty() : Optional.of(Decision.of(Action.ASK, c.holder().accountId(),
                c.freeze().amount(), "We must first check who is asking").asking(open));
    }

    private static List<String> doubtsAboutTheFreeze(ReleaseCase c, RuleBook book) {
        List<String> doubts = new ArrayList<>();
        String basis = c.freeze().basis();
        if (basis == null || !book.inForce(basis, c.holder().bank(), c.now())) {
            doubts.add("The freeze was made under " + (basis == null ? "no document" : basis)
                    + ", which has no force at this bank today");
        }
        if (c.holder().customerId() == null) {
            doubts.add("This bank is not connected, so we cannot see who owns the account");
        }
        return doubts;
    }

    /** By id when we know it, then by the exact amount, then the newest payment that is large enough. */
    private static Optional<Entry> frozenPayment(ReleaseCase c) {
        List<Entry> payments = c.ledger().newestFirst().stream().filter(Entry::in)
                .filter(e -> c.freeze().activeFrom() == null || !e.at().isAfter(c.freeze().activeFrom())).toList();
        return payments.stream().filter(e -> c.freeze().refs().contains(e.ref()))
                .max(Comparator.comparingLong(Entry::amount))
                .or(() -> payments.stream().filter(e -> e.amount() == c.freeze().amount()).findFirst())
                .or(() -> payments.stream().filter(e -> e.amount() > c.freeze().amount()).findFirst());
    }

    private static boolean stolen(ReleaseCase c, Entry payment) {
        return c.stolenRefs().contains(payment.ref())
                || payment.other() != null && c.trailAccounts().contains(payment.other());
    }

    /**
     * Judges what the holder did with all of tonight's money, not only the frozen payment: a sold account can
     * hold one honest-looking payment while strangers' money runs through it. Frozen money cannot have left.
     */
    private Score score(ReleaseCase c, Entry payment, RuleBook book) {
        String account = c.holder().accountId();
        OffsetDateTime night = history.nightBefore(c.now());
        List<Theft> received = c.ledger().newestFirst().stream().filter(Entry::in)
                .filter(e -> !e.at().isBefore(night) || e.ref().equals(payment.ref()))
                .map(e -> new Theft(e.ref(), e.at(), e.amount(), e.other(), account, c.holder().bank())).toList();
        Hold frozen = new Hold(account, Set.of(payment.ref()), c.freeze().amount(), payment.at(), null);
        Place place = Tracer.trace(new Tracer.Request(received, List.of(c.ledger()), List.of(frozen), Set.of(), 1))
                .place(account).orElseThrow();
        return new Scorer(rules, book).score(new Situation(c.holder(), 0, place.received(),
                place.leftWithin(rules.fastExit()), null, null, null, c.trailAccounts().contains(account), false,
                history.firstTimeSenders(c.ledger(), c.now()), history.regular(c.ledger(), payment), false, false,
                c.now()));
    }

    /**
     * City Notice 3 part 3 protects an honest shop even when the buyer's money was stolen. The signal already
     * means a business account with steady months whose money did not leave fast. Agents are not shops.
     */
    private boolean establishedShop(ReleaseCase c, RuleBook book, Entry payment, Score score) {
        return score.level() == Level.LOW && score.has(SignalKind.STEADY_BUSINESS)
                && !score.has(SignalKind.NEW_ACCOUNT) && ordinarySize(c, book, payment);
    }

    /** Not proven, and so false, when neither the bank's range nor an earlier payment can be seen. */
    private boolean ordinarySize(ReleaseCase c, RuleBook book, Entry payment) {
        long usual = book.usual(c.holder().bank(), c.holder().type(), false, c.now()).map(Usual::largestPayment).orElse(0L);
        long largest = earlierPayments(c, payment).stream().mapToLong(Entry::amount).max().orElse(0);
        return payment.amount() <= Math.max(usual, largest) * rules.farAboveRange();
    }

    /** Payments of the same night are no history: they can be part of the same theft. */
    private List<Entry> earlierPayments(ReleaseCase c, Entry payment) {
        OffsetDateTime night = history.nightBefore(payment.at());
        return c.ledger().newestFirst().stream().filter(e -> e.in() && e.at().isBefore(night)).toList();
    }

    /** Why the explanation and the records do not fit. Empty when they do. */
    private Optional<String> disagreement(ReleaseCase c, RuleBook book, Entry payment, boolean shopOrAgent) {
        if (!c.source().senderMatches()) {
            return Optional.of("The records show another sender than the caller named");
        }
        if (c.source().amount() != null && !rules.closeTo(c.source().amount(), payment.amount())) {
            return Optional.of("The caller named another amount than the records show");
        }
        if (shopOrAgent) {
            return Optional.empty();
        }
        boolean paidBefore = Boolean.TRUE.equals(payment.dealtBefore())
                || payment.other() != null && earlierPayments(c, payment).stream()
                        .anyMatch(e -> payment.other().equals(e.other()));
        if (!paidBefore) {
            return Optional.of("The sender never paid this account before, so the records do not support the story");
        }
        return ordinarySize(c, book, payment) ? Optional.empty()
                : Optional.of("The payment is far larger than is ordinary for this account");
    }

    private static List<Evidence> evidence(ReleaseCase c, Entry payment) {
        String account = c.holder().accountId();
        return Stream.concat(Stream.of(Evidence.of(payment.ref(), EvidenceKind.TRACE, account),
                Evidence.of(account, EvidenceKind.ACCOUNT_CHECK, account)),
                c.evidence().stream().filter(e -> e.about(account))).toList();
    }
}
