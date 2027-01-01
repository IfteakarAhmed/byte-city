package com.goldenhour.trace;

import java.time.OffsetDateTime;
import java.util.Set;

/** Frozen money cannot leave. refs are the transfers that brought it in; until is null while it holds. */
public record Hold(String accountId, Set<String> refs, long amount, OffsetDateTime from, OffsetDateTime until) {

    public Hold {
        refs = Set.copyOf(refs);
    }

    boolean covers(String account, OffsetDateTime at) {
        return accountId.equals(account) && !at.isBefore(from) && (until == null || at.isBefore(until));
    }
}
