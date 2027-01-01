package com.goldenhour.trace;

import java.time.Duration;
import java.util.List;
import java.util.Set;

/** What the stolen money did at one account. refs are the transfers that brought it there. */
public record Place(String accountId, String bank, int hop, long received, long held, List<Exit> exits,
                    List<String> refs, Set<String> payers) {

    /** Stolen money that left, and how long it had stayed. */
    public record Exit(long amount, Duration stayed) {
    }

    public long left() {
        return exits.stream().mapToLong(Exit::amount).sum();
    }

    public long leftWithin(Duration limit) {
        return exits.stream().filter(e -> e.stayed().compareTo(limit) <= 0).mapToLong(Exit::amount).sum();
    }
}
