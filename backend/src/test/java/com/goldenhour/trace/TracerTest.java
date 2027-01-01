package com.goldenhour.trace;

import static com.goldenhour.TestCity.VICTIM;
import static com.goldenhour.TestCity.minute;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.goldenhour.TestCity;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class TracerTest {
    private final TestCity city = new TestCity();

    private Trace trace(List<Hold> holds, String... accounts) {
        return Tracer.trace(new Tracer.Request(city.thefts(), Stream.of(accounts).map(city::ledger).toList(), holds,
                Set.of(VICTIM), 1));
    }

    private static long held(Trace t, String account) {
        return t.place(account).map(Place::held).orElse(0L);
    }

    @Test
    void followsEveryBranchOfTheExample() {
        city.account("NB-7001", "PERSONAL", 0).account("DW-3001", "PERSONAL", 0).account("OH-9001", "PERSONAL", 0);
        String stolen = city.steal(0, "NB-7001", 85_000);
        city.pay(2, "NB-7001", "DW-3001", 50_000);
        city.pay(3, "NB-7001", "OH-9001", 33_000);
        city.pay(5, "DW-3001", "CASH", 20_000);

        Trace t = trace(List.of(), "NB-7001", "DW-3001", "OH-9001");

        assertEquals(2_000, held(t, "NB-7001"));
        assertEquals(30_000, held(t, "DW-3001"));
        assertEquals(33_000, held(t, "OH-9001"));
        assertEquals(20_000, t.cashedOut());
        assertEquals(85_000, t.held() + t.cashedOut());
        assertEquals(List.of(stolen), t.place("NB-7001").orElseThrow().refs());
        assertEquals(2, t.place("DW-3001").orElseThrow().hop());
        assertTrue(t.toLookUp().isEmpty());
    }

    @Test
    void theNewestMoneyLeavesFirstAndOwnMoneyStaysAtTheBottom() {
        city.account("NB-7001", "PERSONAL", 10_000);
        city.steal(0, "NB-7001", 40_000);
        city.pay(1, "OH-5001", "NB-7001", 5_000);
        city.pay(2, "NB-7001", "CASH", 12_000);

        Trace t = trace(List.of(), "NB-7001");

        assertEquals(7_000, t.cashedOut());
        assertEquals(33_000, held(t, "NB-7001"));
    }

    @Test
    void keepsTheOrderInsideOneMinuteAcrossAccounts() {
        city.account("NB-7001", "PERSONAL", 30_000).account("DW-3001", "PERSONAL", 30_000);
        city.steal(0, "NB-7001", 30_000);
        city.pay(0, "NB-7001", "DW-3001", 30_000);
        city.pay(0, "DW-3001", "CASH", 30_000);

        assertEquals(30_000, trace(List.of(), "DW-3001", "NB-7001").cashedOut());
        assertEquals(30_000, trace(List.of(), "NB-7001", "DW-3001").cashedOut());
    }

    @Test
    void aCashOutBeforeTheTheftInTheSameMinuteIsNotStolenMoney() {
        city.account("NB-7001", "PERSONAL", 30_000);
        city.pay(0, "NB-7001", "CASH", 30_000);
        city.steal(0, "NB-7001", 30_000);

        Trace t = trace(List.of(), "NB-7001");

        assertEquals(0, t.cashedOut());
        assertEquals(30_000, held(t, "NB-7001"));
    }

    @Test
    void anUnconnectedBankHasAnEndlessCleanFloor() {
        city.unconnected("SKY").account("SK-4001", "PERSONAL", 0);
        city.steal(0, "SK-4001", 10_000);
        city.pay(1, "SK-4001", "CASH", 25_000);

        Trace t = trace(List.of(), "SK-4001");

        assertEquals(10_000, t.cashedOut());
        assertEquals(0, held(t, "SK-4001"));
        assertTrue(t.notes().isEmpty());
    }

    @Test
    void saysWhatItCannotSeeAndWhatToLookUpNext() {
        city.account("SK-4001", "PERSONAL", 0).account("NB-7001", "PERSONAL", 0);
        city.steal(0, "SK-4001", 10_000);
        String hidden = city.pay(1, "SK-4001", "OH-9001", 4_000);
        city.pay(2, "SK-4001", "NB-7001", 5_000);
        Ledger seen = city.ledger("SK-4001");
        Ledger limited = new Ledger(seen.accountId(), seen.bank(), null, seen.newestFirst().stream()
                .map(e -> e.ref().equals(hidden) ? new Entry(e.ref(), e.at(), e.direction(), e.amount(), null,
                        e.otherBank(), false) : e).toList());

        Trace t = Tracer.trace(new Tracer.Request(city.thefts(), List.of(limited), List.of(), Set.of(VICTIM), 100));

        assertEquals(4_000, t.outOfSight());
        assertEquals(Set.of("NB-7001"), t.toLookUp());
        assertEquals(10_000, t.held() + t.cashedOut() + t.outOfSight());
    }

    @Test
    void frozenMoneyCannotLeaveSoLaterSpendingIsNotStolen() {
        city.account("NB-7001", "PERSONAL", 20_000).account("OH-9001", "PERSONAL", 0);
        String stolen = city.steal(0, "NB-7001", 50_000);
        city.pay(20, "NB-7001", "OH-9001", 15_000);
        Hold active = new Hold("NB-7001", Set.of(stolen), 50_000, minute(10), null);
        Hold lapsed = new Hold("NB-7001", Set.of(stolen), 50_000, minute(10), minute(15));

        assertEquals(50_000, held(trace(List.of(active), "NB-7001", "OH-9001"), "NB-7001"));
        assertEquals(0, held(trace(List.of(active), "NB-7001", "OH-9001"), "OH-9001"));
        assertEquals(15_000, held(trace(List.of(lapsed), "NB-7001", "OH-9001"), "OH-9001"));
    }

    @Test
    void doesNotFollowMoneyBehindABystander() {
        city.account("NB-7001", "BUSINESS", 0).account("OH-9001", "PERSONAL", 0);
        city.steal(0, "NB-7001", 50_000);
        city.pay(1, "NB-7001", "OH-9001", 50_000);

        Trace t = Tracer.trace(new Tracer.Request(city.thefts(),
                List.of(city.ledger("NB-7001"), city.ledger("OH-9001")), List.of(), Set.of(VICTIM, "NB-7001"), 1));

        assertEquals(50_000, held(t, "NB-7001"));
        assertEquals(0, held(t, "OH-9001"));
    }

    @Test
    void remembersHowLongTheMoneyStayed() {
        city.account("NB-7001", "PERSONAL", 0);
        city.steal(0, "NB-7001", 10_000);
        city.pay(5, "NB-7001", "CASH", 6_000);
        city.pay(45, "NB-7001", "CASH", 3_000);

        Place p = trace(List.of(), "NB-7001").place("NB-7001").orElseThrow();

        assertEquals(9_000, p.left());
        assertEquals(6_000, p.leftWithin(Duration.ofMinutes(30)));
    }

    @Test
    void aTransferListedTwiceCountsOnce() {
        city.account("NB-7001", "PERSONAL", 0);
        city.steal(0, "NB-7001", 10_000);
        city.pay(1, "NB-7001", "CASH", 4_000);
        Ledger once = city.ledger("NB-7001");
        List<Entry> twice = Stream.concat(once.newestFirst().stream(), once.newestFirst().stream()).toList();

        Trace t = Tracer.trace(new Tracer.Request(city.thefts(),
                List.of(new Ledger(once.accountId(), once.bank(), once.balance(), twice)), List.of(), Set.of(VICTIM), 1));

        assertEquals(4_000, t.cashedOut());
        assertEquals(6_000, held(t, "NB-7001"));
    }

    static List<Long> seeds() {
        return IntStream.range(0, 500).mapToObj(Long::valueOf).toList();
    }

    /**
     * Random transfers, many in the same minute, some banks not connected. A model that moves single Taka in
     * the true order must agree with the tracer, which sees only each account's own list.
     */
    @ParameterizedTest
    @MethodSource("seeds")
    void heldPlusCashedOutIsAlwaysTheLoss(long seed) {
        Random random = new Random(seed);
        List<String> ids = List.of("BC-1", "DW-2", "NB-3", "OH-4", "SK-5", "SK-6");
        city.unconnected("SKY");
        Map<String, Deque<Boolean>> model = new HashMap<>();
        Map<String, Long> balance = new HashMap<>();
        for (String id : ids) {
            int opening = random.nextInt(40);
            city.account(id, "PERSONAL", opening);
            balance.put(id, (long) opening);
            model.put(id, new ArrayDeque<>(Collections.nCopies(id.startsWith("SK") ? 5_000 : opening, false)));
        }
        long loss = 0;
        long cashed = 0;
        int minute = 0;
        for (int i = 0; i < 60; i++) {
            minute += random.nextInt(3) == 0 ? 1 : 0;
            String from = ids.get(random.nextInt(ids.size()));
            String to = random.nextInt(4) == 0 ? "CASH" : ids.get(random.nextInt(ids.size()));
            if (i % 25 == 0) {
                long amount = 20 + random.nextInt(80);
                city.steal(minute, from, amount);
                Collections.nCopies((int) amount, true).forEach(model.get(from)::push);
                balance.merge(from, amount, Long::sum);
                loss += amount;
            } else if (!from.equals(to) && balance.get(from) > 0) {
                int amount = 1 + random.nextInt(balance.get(from).intValue());
                city.pay(minute, from, to, amount);
                List<Boolean> taken = new ArrayList<>();
                for (int k = 0; k < amount; k++) {
                    taken.add(model.get(from).pop());
                }
                balance.merge(from, (long) -amount, Long::sum);
                if (to.equals("CASH")) {
                    cashed += taken.stream().filter(b -> b).count();
                } else {
                    taken.reversed().forEach(model.get(to)::push);
                    balance.merge(to, (long) amount, Long::sum);
                }
            }
        }
        List<Ledger> shuffled = new ArrayList<>(ids.stream().map(city::ledger).toList());
        Collections.shuffle(shuffled, random);

        Trace t = Tracer.trace(new Tracer.Request(city.thefts(), shuffled, List.of(), Set.of(VICTIM), 1));

        assertEquals(loss, t.held() + t.cashedOut());
        assertEquals(cashed, t.cashedOut());
        for (String id : ids) {
            assertEquals(model.get(id).stream().filter(b -> b).count(), held(t, id), id);
        }
    }
}
