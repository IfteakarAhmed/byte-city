package com.goldenhour.trace;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * An account's transfers, newest first as the city sends them. Balance is null at a bank that is not
 * connected. It must be read together with the list, or the opening balance is wrong.
 */
public record Ledger(String accountId, String bank, Long balance, List<Entry> newestFirst) {

    public Ledger {
        newestFirst = withoutRepeats(newestFirst);
    }

    /** Two pages of a list can overlap. */
    private static List<Entry> withoutRepeats(List<Entry> entries) {
        Map<String, Entry> byRef = new LinkedHashMap<>();
        entries.forEach(e -> byRef.putIfAbsent(e.ref(), e));
        return List.copyOf(byRef.values());
    }

    public boolean connected() {
        return balance != null;
    }

    /** Times are whole minutes, so the sort must be stable to keep the order inside a minute. */
    public List<Entry> oldestFirst() {
        return newestFirst.reversed().stream().sorted(Comparator.comparing(Entry::at)).toList();
    }

    long openingBalance() {
        return balance - newestFirst.stream().mapToLong(e -> e.in() ? e.amount() : -e.amount()).sum();
    }
}
