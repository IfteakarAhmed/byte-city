package com.goldenhour.decide;

import com.goldenhour.rules.Evidence;
import com.goldenhour.trace.Ledger;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

/**
 * All saved facts of one release request. stolenRefs are the transfers that carried stolen money in our own
 * theft cases, trailAccounts the suspects there. source is null until the caller answered SOURCE_OF_MONEY.
 */
public record ReleaseCase(Caller caller, Holder holder, Ledger ledger, FreezeState freeze, Source source,
                          Set<String> stolenRefs, Set<String> trailAccounts, List<Evidence> evidence,
                          OffsetDateTime now) {

    /** customerId comes from the login. The answers are null until we have them. */
    public record Caller(String customerId, Boolean codeCorrect, Boolean activityCorrect) {
    }

    /** senderMatches: the person the caller named is the one who sent the payment in the records. */
    public record Source(boolean senderMatches, Long amount) {
    }
}
