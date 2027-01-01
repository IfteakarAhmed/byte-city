package com.goldenhour.rules;

import com.goldenhour.rules.Card.Action;
import com.goldenhour.rules.Card.NightChannel;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** The bank rules of one run. It never changes: a rule change gives a new book. */
public final class RuleBook {
    private static final String CITY = "CITY";

    /** City Notice 1, rule 3: a circular wins over a manual, and then the later effective date wins. */
    private static final Comparator<Card> PRECEDENCE =
            Comparator.comparing((Card c) -> c.kind() == Card.Kind.CIRCULAR).thenComparing(Card::effective);

    private final List<Card> cards;
    private final Set<String> issuers;
    private final Map<String, Map<String, Usual>> usual;
    private final List<UsualException> exceptions;

    /** A higher monthly total that a later circular allows for some time, only for study fees. */
    public record UsualException(String bank, String type, long monthlyIn, LocalDate until) {
    }

    public RuleBook(List<Card> cards, Set<String> issuers, Map<String, Map<String, Usual>> usual,
                    List<UsualException> exceptions) {
        this.cards = List.copyOf(cards);
        this.issuers = Set.copyOf(issuers);
        this.usual = usual;
        this.exceptions = List.copyOf(exceptions);
    }

    public RuleBook with(RuleChange change) {
        List<Card> kept = cards.stream()
                .filter(c -> !c.documentId().equals(change.withdrawn()))
                .filter(c -> change.cards().stream().noneMatch(c::sameRuleAs))
                .map(c -> c.nightChannel() != null && change.withdrawn().equals(c.nightChannel().source())
                        ? c.withNightChannel(null) : c)
                .toList();
        List<Card> added = change.cards().stream().map(c -> keepNightChannel(c, change.withdrawn())).toList();
        return new RuleBook(Stream.concat(kept.stream(), added.stream()).toList(), issuers, usual, exceptions);
    }

    /** The night desk can come from its own circular, which stays in force when the manual is replaced. */
    private Card keepNightChannel(Card added, String withdrawn) {
        if (added.action() != Action.FREEZE || added.nightChannel() != null) {
            return added;
        }
        NightChannel still = cards.stream()
                .filter(c -> c.bank().equals(added.bank()) && c.action() == Action.FREEZE)
                .map(Card::nightChannel)
                .filter(n -> n != null && !n.source().equals(withdrawn))
                .findFirst().orElse(null);
        return added.withNightChannel(still);
    }

    public List<Card> cardsOf(String documentId) {
        return cards.stream().filter(c -> c.documentId().equals(documentId)).toList();
    }

    /** The smallest amount above which some bank wants a police report. */
    public Optional<Long> policeReportOver(OffsetDateTime at) {
        return cards.stream().filter(c -> c.fileType() == EvidenceKind.POLICE_REPORT && c.fileRequiredOver() != null)
                .filter(c -> hasForce(c, c.bank(), at)).map(Card::fileRequiredOver).min(Comparator.naturalOrder());
    }

    /** Above this amount the bank wants an approval before the freeze request. */
    public Optional<Long> approvalOver(String bank, OffsetDateTime at) {
        return cards.stream().filter(c -> c.action() == Action.FREEZE && hasForce(c, bank, at))
                .max(PRECEDENCE).map(Card::approvalOver);
    }

    public boolean inForce(String documentId, String bank, OffsetDateTime at) {
        return cards.stream().anyMatch(c -> c.documentId().equals(documentId) && hasForce(c, bank, at));
    }

    public boolean hasAuthority(String issuer, String bank) {
        return issuer != null && issuers.contains(issuer)
                && (bank == null || bank.equals(issuer) || CITY.equals(issuer));
    }

    private boolean hasForce(Card c, String bank, OffsetDateTime at) {
        return issuers.contains(c.issuer())
                && (bank.equals(c.issuer()) || CITY.equals(c.issuer()))
                && bank.equals(c.bank())
                && !c.effective().isAfter(CityTime.date(at));
    }

    private Optional<Card> best(Action action, RuleQuery q, Predicate<Card> route) {
        return cards.stream().filter(c -> c.action() == action && hasForce(c, q.bank(), q.at()))
                .filter(route).max(PRECEDENCE);
    }

    /**
     * A temporary and a permanent freeze are two routes, not two versions of one rule, so precedence is
     * decided inside each route. Permanent is better when we can meet its file requirement.
     */
    public RuleChoice freeze(RuleQuery q) {
        Optional<Card> permanent = best(Action.FREEZE, q, c -> !c.temporary());
        Optional<Card> temporary = best(Action.FREEZE, q, Card::temporary);
        return permanent.filter(c -> !fileMissing(c, q)).or(() -> temporary).or(() -> permanent)
                .map(c -> check(c, q))
                .orElseGet(() -> noRule(q));
    }

    /**
     * A temporary freeze is confirmed under the bank's confirm rule. A permanent one is confirmed only when
     * its rule changed, and then it must meet the new freeze rule.
     */
    public RuleChoice confirm(RuleQuery q, boolean temporary) {
        return best(temporary ? Action.CONFIRM : Action.FREEZE, q, c -> !c.temporary())
                .map(c -> new RuleChoice(c, List.of(q.amount()), null, missing(c, q), null, List.of()))
                .orElseGet(() -> noRule(q));
    }

    public RuleChoice release(RuleQuery q) {
        return best(Action.RELEASE, q, c -> true)
                .map(c -> new RuleChoice(c, List.of(q.amount()), null, missing(c, q), null, List.of()))
                .orElseGet(() -> noRule(q));
    }

    private static RuleChoice noRule(RuleQuery q) {
        return RuleChoice.blocked(null, "No rule of " + q.bank() + " in force allows this");
    }

    private static RuleChoice check(Card c, RuleQuery q) {
        if (q.askedBefore() && Boolean.FALSE.equals(c.secondRequestSameCase())) {
            return RuleChoice.blocked(c, c.documentId() + " allows one request per account in a case");
        }
        List<String> unsure = new ArrayList<>();
        if (q.askedBefore() && c.secondRequestSameCase() == null) {
            unsure.add(c.documentId() + " does not say if a second request in one case is allowed");
        }
        List<Long> requests = split(c, q.amount());
        if (requests.stream().mapToLong(Long::longValue).sum() < q.amount()) {
            unsure.add(c.documentId() + " allows only " + c.maxPerRequest() + " Tk and no second request");
        }
        NightChannel night = c.nightChannel();
        String channel = night != null && night.covers(CityTime.time(q.at())) ? night.value() : null;
        return new RuleChoice(c, requests, channel, missing(c, q), null, unsure);
    }

    private static List<Long> split(Card c, long amount) {
        if (c.maxPerRequest() == null) {
            return List.of(amount);
        }
        List<Long> parts = new ArrayList<>();
        long rest = amount;
        do {
            parts.add(Math.min(rest, c.maxPerRequest()));
            rest -= parts.getLast();
        } while (rest > 0 && Boolean.TRUE.equals(c.splitAllowed()));
        return parts;
    }

    private static List<EvidenceKind> missing(Card c, RuleQuery q) {
        List<EvidenceKind> missing = new ArrayList<>(c.requiredEvidence().stream().filter(k -> !holds(q, k)).toList());
        if (fileMissing(c, q)) {
            missing.add(c.fileType());
        }
        if (c.approvalOver() != null && q.amount() > c.approvalOver() && !approved(q)) {
            missing.add(EvidenceKind.APPROVAL);
        }
        return missing.stream().distinct().toList();
    }

    private static boolean fileMissing(Card c, RuleQuery q) {
        return c.fileRequiredOver() != null && q.amount() > c.fileRequiredOver() && !holds(q, c.fileType());
    }

    private static boolean holds(RuleQuery q, EvidenceKind kind) {
        return q.evidence().stream().anyMatch(e -> e.kind() == kind);
    }

    private static boolean approved(RuleQuery q) {
        return q.evidence().stream().anyMatch(e -> e.kind() == EvidenceKind.APPROVAL
                && Objects.requireNonNullElse(e.amount(), 0L) >= q.amount());
    }

    /** Empty when the bank gives no range for this type, as for a business. */
    public Optional<Usual> usual(String bank, String type, boolean goesToUniversity, OffsetDateTime at) {
        Optional<Usual> base = Optional.ofNullable(usual.getOrDefault(bank, Map.of()).get(type));
        Optional<UsualException> exception = exceptions.stream()
                .filter(e -> e.bank().equals(bank) && e.type().equals(type))
                .filter(e -> goesToUniversity && !CityTime.date(at).isAfter(e.until()))
                .findFirst();
        return base.map(u -> exception.map(e -> new Usual(e.monthlyIn(), u.largestPayment())).orElse(u));
    }
}
