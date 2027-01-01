package com.goldenhour.trace;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Follows stolen money, last in, first out, along every branch. A pure function of its request. */
public final class Tracer {

    /**
     * stopAt: accounts whose money we do not follow further, such as the victim and honest shops.
     * followFrom: the smallest stolen amount that is worth another look-up.
     */
    public record Request(List<Theft> thefts, Collection<Ledger> ledgers, List<Hold> holds, Set<String> stopAt,
                          long followFrom) {
    }

    private final Request request;
    private final Map<String, Theft> thefts;
    private final Map<String, Ledger> ledgers;
    private final Map<String, MoneyStack> stacks = new HashMap<>();
    private final Map<String, Visit> visits = new LinkedHashMap<>();
    private final List<Flow> flows = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();
    private long cashedOut;
    private long outOfSight;

    private Tracer(Request request) {
        this.request = request;
        this.thefts = request.thefts().stream().collect(Collectors.toMap(Theft::ref, t -> t, (a, b) -> a));
        this.ledgers = request.ledgers().stream().collect(Collectors.toMap(Ledger::accountId, l -> l));
    }

    public static Trace trace(Request request) {
        return new Tracer(request).run();
    }

    private Trace run() {
        Timeline.of(request.ledgers(), thefts.values()).forEach(this::move);
        List<Place> places = visits.entrySet().stream().map(e -> place(e.getKey(), e.getValue()))
                .sorted(Comparator.comparingInt(Place::hop)).toList();
        Set<String> toLookUp = places.stream()
                .filter(p -> p.received() >= request.followFrom())
                .map(Place::accountId)
                .filter(a -> !ledgers.containsKey(a) && !request.stopAt().contains(a))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        long loss = thefts.values().stream().mapToLong(Theft::amount).sum();
        return new Trace(loss, places, cashedOut, outOfSight, flows, toLookUp, notes);
    }

    private Place place(String accountId, Visit v) {
        return new Place(accountId, v.bank, v.hop, v.received, stack(accountId).stolen(), v.exits, v.refs, v.payers);
    }

    private void move(Movement m) {
        boolean theft = thefts.containsKey(m.ref());
        List<Layer> block = (theft ? List.of(new Layer(m.ref(), true, m.amount(), m.at())) : takeFromSender(m))
                .stream().map(l -> new Layer(m.ref(), l.stolen(), l.amount(), m.at())).toList();
        long stolen = block.stream().filter(Layer::stolen).mapToLong(Layer::amount).sum();
        if (stolen > 0) {
            arrive(m, stolen, theft);
        }
        if (m.to() != null && !Entry.CASH.equals(m.to())) {
            stack(m.to()).put(block);
        }
    }

    private List<Layer> takeFromSender(Movement m) {
        if (m.from() == null || Entry.CASH.equals(m.from()) || request.stopAt().contains(m.from())) {
            return List.of(new Layer(m.ref(), false, m.amount(), m.at()));
        }
        List<Hold> active = request.holds().stream().filter(h -> h.covers(m.from(), m.at())).toList();
        List<Layer> taken = stack(m.from()).take(m.amount(), active);
        taken.stream().filter(Layer::stolen).forEach(l -> visits.get(m.from()).exits
                .add(new Place.Exit(l.amount(), Duration.between(l.since(), m.at()))));
        return taken;
    }

    private void arrive(Movement m, long stolen, boolean theft) {
        flows.add(new Flow(m.ref(), m.from(), m.to(), m.toBank(), stolen, m.at()));
        if (m.to() == null) {
            outOfSight += stolen;
            notes.add("We cannot see where " + m.ref() + " went");
        } else if (Entry.CASH.equals(m.to())) {
            cashedOut += stolen;
        } else {
            int hop = theft ? 1 : visits.get(m.from()).hop + 1;
            Visit visit = visits.computeIfAbsent(m.to(), a -> new Visit(m.toBank(), hop));
            visit.hop = Math.min(visit.hop, hop);
            visit.received += stolen;
            visit.refs.add(m.ref());
            if (!theft) {
                visit.payers.add(m.from());
            }
        }
    }

    private MoneyStack stack(String accountId) {
        return stacks.computeIfAbsent(accountId, this::openingStack);
    }

    private MoneyStack openingStack(String accountId) {
        Ledger ledger = ledgers.get(accountId);
        if (ledger == null || !ledger.connected()) {
            return MoneyStack.endless();
        }
        if (ledger.openingBalance() < 0) {
            notes.add("The balance and the transfers of " + accountId + " do not add up");
        }
        return MoneyStack.opening(ledger.openingBalance());
    }

    private static final class Visit {
        private final String bank;
        private final List<Place.Exit> exits = new ArrayList<>();
        private final List<String> refs = new ArrayList<>();
        private final Set<String> payers = new LinkedHashSet<>();
        private int hop;
        private long received;

        private Visit(String bank, int hop) {
            this.bank = bank;
            this.hop = hop;
        }
    }
}
