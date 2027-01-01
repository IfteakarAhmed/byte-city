package com.goldenhour.decide;

import com.goldenhour.rules.CityTime;
import com.goldenhour.trace.Entry;
import com.goldenhour.trace.Ledger;
import com.goldenhour.trace.Theft;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.stream.Stream;

/** Reads habits out of transfer lists. */
final class History {
    private final DecisionRules rules;

    History(DecisionRules rules) {
        this.rules = rules;
    }

    /** paid is null when we cannot see it. A dealt_before flag does not say who paid whom. */
    record Dealing(Boolean paid, boolean directionKnown) {
    }

    /** Payments of the same night prove nothing: the thief may have made them too. */
    Dealing dealing(List<Theft> intoAccount, Ledger victim, Ledger holder) {
        Theft first = intoAccount.stream().min(Comparator.comparing(Theft::at)).orElseThrow();
        OffsetDateTime night = nightBefore(first.at());
        if (victim != null && victim.connected()) {
            return new Dealing(paidEarlier(victim, Entry.Direction.OUT, first.toAccount(), night), true);
        }
        if (holder != null && holder.connected()) {
            return new Dealing(paidEarlier(holder, Entry.Direction.IN, first.fromAccount(), night), true);
        }
        Optional<Boolean> flag = Stream.of(Optional.ofNullable(holder), Optional.ofNullable(victim))
                .flatMap(Optional::stream).flatMap(l -> l.newestFirst().stream())
                .filter(e -> e.ref().equals(first.ref()) && e.dealtBefore() != null)
                .map(Entry::dealtBefore).findFirst();
        return new Dealing(flag.orElse(null), false);
    }

    /** Did the victim pay this holder before that night? Null when neither side's list can be seen. */
    Boolean paidByVictim(String victimId, Ledger victim, String holderId, Ledger holder, OffsetDateTime theft) {
        OffsetDateTime night = nightBefore(theft);
        if (victim != null && victim.connected()) {
            return paidEarlier(victim, Entry.Direction.OUT, holderId, night);
        }
        return holder != null && holder.connected() ? paidEarlier(holder, Entry.Direction.IN, victimId, night) : null;
    }

    private static boolean paidEarlier(Ledger ledger, Entry.Direction direction, String other, OffsetDateTime until) {
        return ledger.newestFirst().stream()
                .anyMatch(e -> e.direction() == direction && other.equals(e.other()) && e.at().isBefore(until));
    }

    /** Null when the victim's earlier payments cannot be seen. */
    Boolean largestInMonths(List<Theft> intoAccount, Ledger victim) {
        if (victim == null || !victim.connected()) {
            return null;
        }
        OffsetDateTime night = nightBefore(intoAccount.stream().map(Theft::at).min(Comparator.naturalOrder()).orElseThrow());
        OptionalLong earlier = victim.newestFirst().stream().filter(e -> !e.in() && e.at().isBefore(night))
                .mapToLong(Entry::amount).max();
        long now = intoAccount.stream().mapToLong(Theft::amount).max().orElseThrow();
        return earlier.isEmpty() ? null : now > earlier.getAsLong();
    }

    int firstTimeSenders(Ledger ledger, OffsetDateTime now) {
        if (ledger == null) {
            return 0;
        }
        OffsetDateTime night = nightBefore(now);
        return (int) ledger.newestFirst().stream()
                .filter(e -> e.in() && !e.cash() && !e.at().isBefore(night))
                .filter(e -> ledger.connected() ? e.other() != null && !knownBefore(ledger, e.other(), night)
                        : Boolean.FALSE.equals(e.dealtBefore()))
                .map(e -> e.other() != null ? e.other() : e.ref())
                .distinct().count();
    }

    private static boolean knownBefore(Ledger ledger, String other, OffsetDateTime night) {
        return ledger.newestFirst().stream().anyMatch(e -> other.equals(e.other()) && e.at().isBefore(night));
    }

    /** The same sender paid about the same amount in several earlier months. */
    boolean regular(Ledger ledger, Entry payment) {
        if (ledger == null || payment.other() == null) {
            return false;
        }
        YearMonth month = CityTime.month(payment.at());
        return ledger.newestFirst().stream()
                .filter(e -> e.in() && payment.other().equals(e.other()) && rules.closeTo(e.amount(), payment.amount()))
                .map(e -> CityTime.month(e.at())).filter(m -> m.isBefore(month))
                .distinct().count() >= rules.regularMonths();
    }

    /**
     * Is this payment of a size the account knows? Null when neither the bank's range (0 if it gives none) nor
     * an earlier payment can be seen. Payments of the same night are no history: they can be part of the theft.
     */
    Boolean ordinarySize(Ledger ledger, Entry payment, long usualLargest) {
        long known = Math.max(usualLargest,
                earlierPayments(ledger, payment).stream().mapToLong(Entry::amount).max().orElse(0));
        return known == 0 ? null : payment.amount() <= known * rules.farAboveRange();
    }

    List<Entry> earlierPayments(Ledger ledger, Entry payment) {
        OffsetDateTime night = nightBefore(payment.at());
        return ledger.newestFirst().stream().filter(e -> e.in() && e.at().isBefore(night)).toList();
    }

    OffsetDateTime nightBefore(OffsetDateTime at) {
        return at.minus(Duration.ofHours(rules.nightHours()));
    }
}
