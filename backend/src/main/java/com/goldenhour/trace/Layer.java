package com.goldenhour.trace;

import java.time.OffsetDateTime;

/** Money that came in with one transfer. ref is null for the account's own opening money. */
record Layer(String ref, boolean stolen, long amount, OffsetDateTime since) {

    Layer withAmount(long newAmount) {
        return new Layer(ref, stolen, newAmount, since);
    }
}
