package com.goldenhour.casework;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toSet;

import com.goldenhour.city.CityClient;
import com.goldenhour.city.CityData;
import com.goldenhour.city.CityException;
import com.goldenhour.decide.Claim;
import com.goldenhour.engine.Run;
import com.goldenhour.trace.Entry;
import com.goldenhour.trace.Theft;
import com.goldenhour.understand.MessageReading;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Finds the payments a caller means when they name no transaction id. Records decide, never the caller. */
@Component
class TransferFinder {
    private static final Logger log = LoggerFactory.getLogger(TransferFinder.class);
    private static final Duration LOOK_BACK = Duration.ofHours(48);
    private static final double CLOSE = 0.05;
    private static final Duration SAME_BURST = Duration.ofMinutes(15);

    private final CityClient city;

    TransferFinder(CityClient city) {
        this.city = city;
    }

    /** Empty when the claim does not point at payments clearly enough. */
    List<String> find(Run run, Collection<String> accounts, Claim claim, OffsetDateTime messageAt) {
        String to = claim.toAccount() == null ? "" : claim.toAccount();
        if (claim.amount() == null && to.isEmpty()) {
            return List.of();
        }
        List<CityData.AccountTransfer> sent = new ArrayList<>();
        for (String account : accounts) {
            try {
                city.accountTransfers(run.runId(), account, messageAt.minus(LOOK_BACK), null).transfers().stream()
                        .filter(t -> "OUT".equals(t.dir()) && !t.at().isAfter(messageAt)).forEach(sent::add);
            } catch (CityException e) {
                log.warn("run {}: account not searched, {}", run.runKey(), e.code());
            }
        }
        return pick(sent, claim.amount(), to, claim.at());
    }

    /**
     * A thief rarely pays once. When the caller speaks of more than the known payments, other payments made
     * within minutes of them, to receivers the account had never paid, belong to the same theft.
     */
    List<String> others(Run run, List<Theft> known, Long claimed, boolean several) {
        long stolen = known.stream().mapToLong(Theft::amount).sum();
        if (!several && (claimed == null || claimed <= stolen * (1 + CLOSE))) {
            return List.of();
        }
        try {
            return pickOthers(city.accountTransfers(run.runId(), known.getFirst().fromAccount(), null, null)
                    .transfers(), known, claimed, several);
        } catch (CityException e) {
            log.warn("run {}: account not searched, {}", run.runKey(), e.code());
            return List.of();
        }
    }

    /** Pure. Nearest in time first. A total the caller named is never overshot unless they said "more than once". */
    static List<String> pickOthers(List<CityData.AccountTransfer> history, List<Theft> known, Long claimed,
                                   boolean several) {
        OffsetDateTime first = known.stream().map(Theft::at).min(Comparator.naturalOrder()).orElseThrow();
        Set<String> refs = known.stream().map(Theft::ref).collect(toSet());
        Set<String> paidBefore = history.stream()
                .filter(t -> "OUT".equals(t.dir()) && t.other() != null && t.at().isBefore(first.minus(SAME_BURST)))
                .map(CityData.AccountTransfer::other).collect(toSet());
        List<CityData.AccountTransfer> burst = history.stream()
                .filter(t -> "OUT".equals(t.dir()) && t.other() != null && !Entry.CASH.equals(t.otherBank()))
                .filter(t -> !refs.contains(t.ref()) && !paidBefore.contains(t.other()))
                .filter(t -> known.stream().anyMatch(k -> Duration.between(k.at(), t.at()).abs()
                        .compareTo(SAME_BURST) <= 0))
                .sorted(Comparator.comparing(t -> Duration.between(first, t.at()).abs()))
                .toList();
        if (several) {
            long smallest = known.stream().mapToLong(Theft::amount).min().orElseThrow();
            return refs(burst.stream().filter(t -> t.amount() * 2 >= smallest).toList());
        }
        long room = (long) (claimed * (1 + CLOSE)) - known.stream().mapToLong(Theft::amount).sum();
        List<CityData.AccountTransfer> taken = new ArrayList<>();
        for (CityData.AccountTransfer t : burst) {
            // Once the total the caller named is reached, nothing more is theirs.
            if (room > claimed * CLOSE * 2 && t.amount() <= room) {
                taken.add(t);
                room -= t.amount();
            }
        }
        return refs(taken);
    }

    /** Pure. One exact amount, else payments to one receiver that add up to it, else the only near one. */
    static List<String> pick(List<CityData.AccountTransfer> sent, Long amount, String to, OffsetDateTime at) {
        List<CityData.AccountTransfer> possible = to.isEmpty() ? sent
                : sent.stream().filter(t -> to.equals(t.other())).toList();
        if (amount == null) {
            return refs(possible);
        }
        List<CityData.AccountTransfer> exact = possible.stream().filter(t -> t.amount() == amount).toList();
        if (exact.size() == 1) {
            return refs(exact);
        }
        if (!exact.isEmpty()) {
            if (at != null) {
                return refs(List.of(exact.stream()
                        .min(Comparator.comparing(t -> Duration.between(t.at(), at).abs())).orElseThrow()));
            }
            boolean oneReceiver = exact.stream().map(t -> Objects.toString(t.other(), "")).distinct().count() == 1;
            return oneReceiver ? refs(List.of(exact.stream().max(Comparator.comparing(CityData.AccountTransfer::at))
                    .orElseThrow())) : List.of();
        }
        var together = possible.stream().filter(t -> t.other() != null)
                .collect(groupingBy(CityData.AccountTransfer::other)).values().stream()
                .filter(group -> sum(group) == amount).toList();
        if (together.size() == 1) {
            return refs(together.getFirst());
        }
        if (possible.size() > 1 && sum(possible) == amount) {
            return refs(possible);
        }
        List<CityData.AccountTransfer> near = possible.stream()
                .filter(t -> Math.abs(t.amount() - amount) <= amount * CLOSE).toList();
        return near.size() == 1 ? refs(near) : List.of();
    }

    /** The amounts the caller named, together. Null when they named none. */
    static Long total(List<MessageReading.Payment> claimed) {
        List<Long> amounts = claimed.stream().map(MessageReading.Payment::amount).filter(Objects::nonNull).toList();
        return amounts.isEmpty() ? null : amounts.stream().mapToLong(Long::longValue).sum();
    }

    static String first(List<MessageReading.Payment> claimed,
                        java.util.function.Function<MessageReading.Payment, String> field) {
        return claimed.stream().map(field).filter(v -> v != null && !v.isEmpty()).findFirst().orElse("");
    }

    /** "10:30" without am or pm means the latest such time before the message. Null when there is no time. */
    static OffsetDateTime at(String time, OffsetDateTime messageAt) {
        String[] parts = time.split(":");
        if (parts.length != 2 || !parts[0].matches("\\d{1,2}") || !parts[1].matches("\\d{2}")) {
            return null;
        }
        int hour = Integer.parseInt(parts[0]);
        int minute = Integer.parseInt(parts[1]);
        if (hour > 23 || minute > 59) {
            return null;
        }
        OffsetDateTime here = messageAt;
        List<Integer> hours = hour >= 1 && hour <= 12 ? List.of(hour % 24, (hour + 12) % 24) : List.of(hour);
        return hours.stream().map(h -> {
            OffsetDateTime t = here.withHour(h).withMinute(minute).withSecond(0).withNano(0);
            return t.isAfter(here) ? t.minusDays(1) : t;
        }).max(Comparator.naturalOrder()).orElseThrow();
    }

    private static long sum(List<CityData.AccountTransfer> transfers) {
        return transfers.stream().mapToLong(CityData.AccountTransfer::amount).sum();
    }

    private static List<String> refs(List<CityData.AccountTransfer> transfers) {
        return transfers.stream().map(CityData.AccountTransfer::ref).toList();
    }
}
