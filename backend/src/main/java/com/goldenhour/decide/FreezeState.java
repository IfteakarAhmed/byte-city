package com.goldenhour.decide;

import com.goldenhour.trace.Hold;
import java.time.OffsetDateTime;
import java.util.Set;

/**
 * A freeze as we know it. REQUESTED is ours: sent, no result yet. thisCase is false for freezes of other
 * cases and earlier shifts. refs are the transfers it was based on, empty when unknown. activeFrom and
 * endedAt are null until it happened.
 */
public record FreezeState(String freezeId, String accountId, long amount, Status status, boolean temporary,
                          String basis, boolean thisCase, Set<String> refs, OffsetDateTime activeFrom,
                          OffsetDateTime endedAt) {

    public enum Status {REQUESTED, STARTING, ACTIVE, UNDER_REVIEW, LAPSED, RELEASED}

    /** Takes its amount out of what can still be frozen. */
    boolean counts() {
        return status != Status.LAPSED && status != Status.RELEASED;
    }

    boolean canBeReleased() {
        return counts() && status != Status.REQUESTED;
    }

    /** The money is on hold now. Asked for, or accepted but not active yet, is not held. */
    public boolean holds() {
        return status == Status.ACTIVE || status == Status.UNDER_REVIEW;
    }

    boolean heldMoney() {
        return activeFrom != null;
    }

    Hold toHold() {
        return new Hold(accountId, refs, amount, activeFrom, endedAt);
    }
}
