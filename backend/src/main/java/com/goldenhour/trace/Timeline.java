package com.goldenhour.trace;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Puts all lists into one order that keeps the order of every single list. Sorting by time alone is not
 * enough: inside one minute, B's cash-out could come before the payment from A that it was made of.
 */
final class Timeline {
    private final Map<String, Movement> movements = new LinkedHashMap<>();
    private final List<Deque<String>> queues = new ArrayList<>();
    private final Map<String, Integer> waitingIn = new HashMap<>();

    static List<Movement> of(Collection<Ledger> ledgers, Collection<Theft> thefts) {
        Timeline timeline = new Timeline();
        ledgers.forEach(l -> timeline.add(
                l.oldestFirst().stream().map(e -> Movement.of(l.accountId(), l.bank(), e)).toList()));
        thefts.stream().filter(t -> !timeline.movements.containsKey(t.ref()))
                .forEach(t -> timeline.add(List.of(Movement.of(t))));
        return timeline.merge();
    }

    private void add(List<Movement> oldestFirst) {
        Deque<String> queue = new ArrayDeque<>();
        for (Movement m : oldestFirst) {
            movements.merge(m.ref(), m, Movement::fillFrom);
            queue.add(m.ref());
            waitingIn.merge(m.ref(), 1, Integer::sum);
        }
        queues.add(queue);
    }

    private List<Movement> merge() {
        List<Movement> ordered = new ArrayList<>();
        while (ordered.size() < movements.size()) {
            String next = next();
            ordered.add(movements.get(next));
            queues.forEach(q -> q.remove(next));
        }
        return ordered;
    }

    /** The earliest transfer that is first in every list it is in. If lists disagree, the earliest one. */
    private String next() {
        Map<String, Integer> first = new LinkedHashMap<>();
        queues.stream().filter(q -> !q.isEmpty()).forEach(q -> first.merge(q.peek(), 1, Integer::sum));
        Comparator<String> byTime = Comparator.comparing(ref -> movements.get(ref).at());
        return first.keySet().stream().filter(ref -> first.get(ref).equals(waitingIn.get(ref))).min(byTime)
                .orElseGet(() -> first.keySet().stream().min(byTime).orElseThrow());
    }
}
