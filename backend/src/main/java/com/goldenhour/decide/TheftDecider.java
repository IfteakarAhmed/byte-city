package com.goldenhour.decide;

import static java.util.stream.Collectors.toCollection;

import com.goldenhour.decide.Decision.Action;
import com.goldenhour.rules.Evidence;
import com.goldenhour.rules.EvidenceKind;
import com.goldenhour.rules.RuleBook;
import com.goldenhour.rules.RuleChoice;
import com.goldenhour.rules.RuleQuery;
import com.goldenhour.rules.Usual;
import com.goldenhour.trace.Entry;
import com.goldenhour.trace.Flow;
import com.goldenhour.trace.Ledger;
import com.goldenhour.trace.Place;
import com.goldenhour.trace.Theft;
import com.goldenhour.trace.Trace;
import com.goldenhour.trace.Tracer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/** Decides a theft case from its facts alone: the same facts always give the same decisions. */
public final class TheftDecider {
    private final DecisionRules rules;
    private final History history;
    private final Gates gates;

    public TheftDecider(DecisionRules rules) {
        this.rules = rules;
        this.history = new History(rules);
        this.gates = new Gates(rules);
    }

    private record Scored(Trace trace, Map<String, Score> scores) {
    }

    public Outcome decide(TheftCase c, RuleBook book) {
        Gates.Result gate = gates.check(c);
        Scored scored = traceAndScore(c, book);
        Trace trace = scored.trace();
        if (gate.stop().isPresent()) {
            return new Outcome(trace, stopped(c, gate.stop().get(), book), Set.of(), Set.of());
        }
        List<Decision> decisions = new ArrayList<>();
        Set<String> mayHold = new HashSet<>();
        long lossLeft = trace.loss() - frozenHere(c, null);
        for (Place p : onTrail(c, trace)) {
            Score score = scored.scores().get(p.accountId());
            if (score != null) {
                if (mayHold(c, p, score)) {
                    mayHold.add(p.accountId());
                }
                List<Decision> made = decide(c, book, p, score, lossLeft);
                lossLeft -= made.stream().filter(d -> d.action() == Action.FREEZE).mapToLong(Decision::amount).sum();
                made.forEach(d -> decisions.add(d.unsureAbout(gate.unsure())));
            }
        }
        Set<String> toLookUp = toLookUp(c, trace);
        if (toLookUp.isEmpty() && trace.outOfSight() == 0) {
            decisions.addAll(releaseOffTrail(c, trace, book));
        }
        return new Outcome(trace, decisions, toLookUp, mayHold);
    }

    /** The one place that says when we are sure enough to hold money. Everything below High needs the owner's word. */
    private static boolean mayHold(TheftCase c, Place p, Score score) {
        return score.level() == Level.HIGH || score.level() == Level.MEDIUM && c.ownerConfirmed()
                && (p.left() > 0 || score.cannotWait() != null);
    }

    /** Behind a bystander there is only the bystander's own business, so trace again without it. */
    private Scored traceAndScore(TheftCase c, RuleBook book) {
        Set<String> stopAt = new HashSet<>(victims(c));
        while (true) {
            Trace trace = trace(c, stopAt);
            Map<String, Score> scores = scores(c, trace, book);
            Set<String> bystanders = scores.entrySet().stream().filter(e -> e.getValue().bystander())
                    .map(Map.Entry::getKey).collect(toCollection(HashSet::new));
            if (!stopAt.addAll(bystanders)) {
                return new Scored(trace, scores);
            }
        }
    }

    private Trace trace(TheftCase c, Set<String> stopAt) {
        long loss = c.thefts().stream().mapToLong(Theft::amount).sum();
        return Tracer.trace(new Tracer.Request(c.thefts(), c.ledgers().values(),
                c.freezes().stream().filter(FreezeState::heldMoney).map(FreezeState::toHold).toList(),
                Set.copyOf(stopAt), (long) Math.ceil(loss * rules.followShare())));
    }

    private static Set<String> victims(TheftCase c) {
        return c.thefts().stream().map(Theft::fromAccount).collect(toCollection(HashSet::new));
    }

    private List<Place> onTrail(TheftCase c, Trace trace) {
        Set<String> victims = victims(c);
        return trace.places().stream()
                .filter(p -> !victims.contains(p.accountId()) && p.received() >= trace.loss() * rules.followShare())
                .toList();
    }

    private Set<String> toLookUp(TheftCase c, Trace trace) {
        return Stream.concat(trace.toLookUp().stream(), onTrail(c, trace).stream().map(Place::accountId)
                .filter(a -> !c.holders().containsKey(a))).collect(toCollection(LinkedHashSet::new));
    }

    /** Hop by hop, because a later account's score depends on the one that paid it. */
    private Map<String, Score> scores(TheftCase c, Trace trace, RuleBook book) {
        Scorer scorer = new Scorer(rules, book);
        Map<String, Score> scores = new LinkedHashMap<>();
        for (Place p : onTrail(c, trace)) {
            Holder holder = c.holders().get(p.accountId());
            if (holder != null) {
                boolean paidByHigh = p.payers().stream().map(scores::get)
                        .anyMatch(s -> s != null && s.level() == Level.HIGH);
                scores.put(p.accountId(), scorer.score(situation(c, book, trace, p, holder, paidByHigh)));
            }
        }
        return scores;
    }

    private Situation situation(TheftCase c, RuleBook book, Trace trace, Place p, Holder holder,
                                boolean paidByHigh) {
        Ledger ledger = c.ledgers().get(p.accountId());
        List<Theft> direct = c.thefts().stream().filter(t -> t.toAccount().equals(p.accountId())).toList();
        Ledger victim = direct.isEmpty() ? null : c.ledgers().get(direct.getFirst().fromAccount());
        return new Situation(holder, p.hop(), p.received(), p.leftWithin(rules.fastExit()),
                direct.isEmpty() ? null : history.dealing(direct, victim, ledger),
                direct.isEmpty() ? null : history.largestInMonths(direct, victim),
                c.story().fitsTrick(), otherVictim(c, holder), paidByHigh,
                history.firstTimeSenders(ledger, c.now()), regular(trace, p, ledger),
                trace.places().stream().anyMatch(o -> holder.samePhoneAs().contains(o.accountId())),
                toUniversity(c, trace, p), ordinarySize(c, book, p, holder, ledger), paidByVictim(c, p, ledger), c.now());
    }

    /** True as soon as one of the robbed accounts paid the holder before. */
    private Boolean paidByVictim(TheftCase c, Place p, Ledger ledger) {
        List<Boolean> seen = c.thefts().stream().map(t -> history.paidByVictim(t.fromAccount(),
                c.ledgers().get(t.fromAccount()), p.accountId(), ledger, t.at())).toList();
        return seen.contains(true) ? Boolean.TRUE : seen.contains(null) ? null : Boolean.FALSE;
    }

    private static boolean otherVictim(TheftCase c, Holder holder) {
        Set<String> ours = c.thefts().stream().map(Theft::ref).collect(toCollection(HashSet::new));
        return c.otherReports().stream().anyMatch(r -> r.accounts().contains(holder.accountId())
                && !r.victimId().equals(c.victimId()) && !r.victimId().equals(holder.customerId())
                && !r.stolenRefs().isEmpty() && r.stolenRefs().stream().noneMatch(ours::contains));
    }

    /** Judged on the payment that brought most of the stolen money. */
    private boolean regular(Trace trace, Place p, Ledger ledger) {
        return ledger != null && trace.flows().stream().filter(f -> p.accountId().equals(f.to()))
                .max(Comparator.comparingLong(Flow::stolen))
                .flatMap(f -> ledger.newestFirst().stream().filter(e -> e.ref().equals(f.ref())).findFirst())
                .filter(e -> history.regular(ledger, e)).isPresent();
    }

    /** Judged on the largest transfer that brought stolen money. */
    private Boolean ordinarySize(TheftCase c, RuleBook book, Place p, Holder holder, Ledger ledger) {
        if (ledger == null) {
            return null;
        }
        long usual = book.usual(holder.bank(), holder.type(), false, c.now()).map(Usual::largestPayment).orElse(0L);
        return ledger.newestFirst().stream().filter(e -> e.in() && p.refs().contains(e.ref()))
                .max(Comparator.comparingLong(Entry::amount))
                .map(e -> history.ordinarySize(ledger, e, usual)).orElse(null);
    }

    private static boolean toUniversity(TheftCase c, Trace trace, Place p) {
        long paid = trace.flows().stream()
                .filter(f -> p.accountId().equals(f.from()) && f.to() != null && c.universities().contains(f.to()))
                .mapToLong(Flow::stolen).sum();
        return paid > 0 && 2 * paid >= p.left();
    }

    private List<Decision> decide(TheftCase c, RuleBook book, Place p, Score score, long lossLeft) {
        List<Evidence> evidence = evidence(c, p);
        if (score.level() == Level.LOW) {
            return protect(c, book, p, score, evidence);
        }
        long frozen = frozenHere(c, p.accountId());
        long free = Math.min(freeToFreeze(c, p, frozen), lossLeft);
        boolean leaving = p.left() > 0;
        boolean act = mayHold(c, p, score);
        Decision decision;
        if (frozen > 0 && (free <= 0 || !act)) {
            long held = c.freezes().stream().filter(f -> f.thisCase() && f.holds())
                    .filter(f -> f.accountId().equals(p.accountId())).mapToLong(FreezeState::amount).sum();
            decision = Decision.of(Action.KEEP, p.accountId(), held, held > 0 ? "Our freeze covers the stolen money here"
                    : "We asked for a freeze of the stolen money here, and it is not active yet");
        } else if (free <= 0) {
            decision = Decision.of(Action.NOTHING_LEFT, p.accountId(), 0, "The stolen money is no longer here");
        } else if (!act) {
            decision = watch(c, p, free, leaving
                    ? "The money is leaving, but the account owner has not confirmed the report"
                    : "Signs of fraud, but not enough to freeze while the money stays");
        } else {
            decision = freeze(c, book, p, score, evidence, free);
        }
        return List.of(decision.scored(score).with(evidence).unsureAbout(limits(c, p, frozen)));
    }

    private Decision freeze(TheftCase c, RuleBook book, Place p, Score score, List<Evidence> evidence, long amount) {
        boolean askedBefore = c.freezes().stream().anyMatch(f -> f.thisCase() && f.accountId().equals(p.accountId()));
        RuleQuery query = new RuleQuery(p.bank(), amount, c.now(), evidence, askedBefore);
        RuleChoice choice = book.freeze(query);
        if (choice.blocked() != null) {
            return watch(c, p, amount, "We would freeze, but no: " + choice.blocked());
        }
        // A temporary freeze must be confirmed later, so ask now for what that will need.
        Stream<EvidenceKind> needed = Stream.concat(choice.missing().stream(),
                choice.card().temporary() ? book.confirm(query, true).missing().stream() : Stream.empty());
        String reason = score.level() == Level.HIGH ? "Strong signs that the holder is part of the theft"
                : p.left() > 0 ? "Some signs of fraud, and the money has started to leave"
                : "Some signs of fraud, and we do not wait until the money leaves, because waiting can lose it and a "
                        + "freeze can be undone (City Notice 2, CN-02 part 3). The sign: " + score.cannotWait();
        long allowed = choice.requests().stream().mapToLong(Long::longValue).sum();
        return Decision.of(Action.FREEZE, p.accountId(), allowed, reason).under(choice)
                .asking(needed.map(TheftDecider::question).filter(Objects::nonNull).toList());
    }

    private static Ask question(EvidenceKind kind) {
        return switch (kind) {
            case STATEMENT -> Ask.HOW_IT_HAPPENED;
            case POLICE_REPORT -> Ask.POLICE_REPORT;
            case TRACE, ACCOUNT_CHECK, APPROVAL -> null;
        };
    }

    private static Decision watch(TheftCase c, Place p, long amount, String reason) {
        return Decision.of(Action.WATCH, p.accountId(), amount, reason)
                .asking(c.story().fitsTrick() == null ? List.of(Ask.HOW_IT_HAPPENED) : List.of());
    }

    private List<Decision> protect(TheftCase c, RuleBook book, Place p, Score score, List<Evidence> evidence) {
        List<FreezeState> ours = releasable(c, p.accountId());
        if (ours.isEmpty()) {
            return List.of(Decision.of(Action.PROTECT, p.accountId(), p.held(),
                    "The holder is probably not part of the theft").scored(score).with(evidence));
        }
        return ours.stream().map(f -> release(c, book, f, p.bank(), evidence,
                "New facts show that the holder is probably not part of the theft").scored(score)).toList();
    }

    private static Decision release(TheftCase c, RuleBook book, FreezeState f, String bank, List<Evidence> evidence,
                                    String reason) {
        Decision decision = Decision.of(Action.RELEASE, f.accountId(), f.amount(), reason)
                .lifting(f.freezeId()).with(evidence);
        RuleChoice choice = book.release(new RuleQuery(bank, f.amount(), c.now(), evidence, false));
        return choice.blocked() != null ? decision.unsureAbout(List.of(choice.blocked()))
                : decision.under(choice).asking(
                        choice.missing().stream().map(TheftDecider::question).filter(Objects::nonNull).toList());
    }

    /** Our freezes on accounts that the trace no longer reaches. */
    private static List<Decision> releaseOffTrail(TheftCase c, Trace trace, RuleBook book) {
        return releasable(c, null).stream().filter(f -> trace.place(f.accountId()).isEmpty())
                .map(f -> releaseWithoutTrace(c, book, f, "No stolen money reached this account")).toList();
    }

    private static List<Decision> stopped(TheftCase c, Decision stop, RuleBook book) {
        List<FreezeState> wrong = stop.action() == Action.REJECT ? releasable(c, null) : List.of();
        return Stream.concat(Stream.of(stop), wrong.stream()
                .map(f -> releaseWithoutTrace(c, book, f, stop.reason()))).toList();
    }

    private static Decision releaseWithoutTrace(TheftCase c, RuleBook book, FreezeState f, String reason) {
        List<Evidence> evidence = new ArrayList<>(f.refs().stream().sorted()
                .map(ref -> Evidence.of(ref, EvidenceKind.TRACE, f.accountId())).toList());
        evidence.addAll(aboutAccount(c, f.accountId()));
        Holder holder = c.holders().get(f.accountId());
        return holder == null ? Decision.of(Action.RELEASE, f.accountId(), f.amount(), reason).lifting(f.freezeId())
                .with(evidence) : release(c, book, f, holder.bank(), evidence, reason);
    }

    private static List<FreezeState> releasable(TheftCase c, String accountId) {
        return c.freezes().stream().filter(f -> f.thisCase() && f.canBeReleased())
                .filter(f -> accountId == null || accountId.equals(f.accountId())).toList();
    }

    private static List<Evidence> evidence(TheftCase c, Place p) {
        return Stream.concat(p.refs().stream().map(ref -> Evidence.of(ref, EvidenceKind.TRACE, p.accountId())),
                aboutAccount(c, p.accountId()).stream()).toList();
    }

    private static List<Evidence> aboutAccount(TheftCase c, String accountId) {
        Stream<Evidence> check = c.holders().containsKey(accountId)
                ? Stream.of(Evidence.of(accountId, EvidenceKind.ACCOUNT_CHECK, accountId)) : Stream.empty();
        return Stream.concat(check, c.evidence().stream().filter(e -> e.about(accountId))).toList();
    }

    /** Frozen by this case, on one account or on all when accountId is null. */
    private static long frozenHere(TheftCase c, String accountId) {
        return c.freezes().stream().filter(f -> f.thisCase() && f.counts())
                .filter(f -> accountId == null || accountId.equals(f.accountId()))
                .mapToLong(FreezeState::amount).sum();
    }

    private static long freeToFreeze(TheftCase c, Place p, long frozenHere) {
        long stolen = p.held() - frozenHere;
        Ledger ledger = c.ledgers().get(p.accountId());
        return ledger == null || !ledger.connected() ? stolen : Math.min(stolen, unfrozenBalance(c, ledger));
    }

    private static long unfrozenBalance(TheftCase c, Ledger ledger) {
        return ledger.balance() - c.freezes().stream()
                .filter(f -> f.accountId().equals(ledger.accountId()) && f.counts())
                .mapToLong(FreezeState::amount).sum();
    }

    private static List<String> limits(TheftCase c, Place p, long frozenHere) {
        Ledger ledger = c.ledgers().get(p.accountId());
        if (ledger == null) {
            return List.of("We have not read this account's transfers yet");
        }
        if (!ledger.connected()) {
            return List.of("This bank is not connected, so we cannot see the balance");
        }
        return unfrozenBalance(c, ledger) < p.held() - frozenHere
                ? List.of("The unfrozen balance is smaller than the stolen money we traced here") : List.of();
    }
}
