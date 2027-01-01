package com.goldenhour.trace;

import java.time.OffsetDateTime;

/** One transfer, put together from every list it appears in. An unknown side is null. */
record Movement(String ref, OffsetDateTime at, long amount, String from, String to, String toBank) {

    static Movement of(String accountId, String bank, Entry e) {
        String other = e.cash() ? Entry.CASH : e.other();
        return e.in()
                ? new Movement(e.ref(), e.at(), e.amount(), other, accountId, bank)
                : new Movement(e.ref(), e.at(), e.amount(), accountId, other, e.otherBank());
    }

    static Movement of(Theft t) {
        return new Movement(t.ref(), t.at(), t.amount(), t.fromAccount(), t.toAccount(), t.toBank());
    }

    Movement fillFrom(Movement o) {
        return new Movement(ref, at, amount, from != null ? from : o.from, to != null ? to : o.to,
                toBank != null ? toBank : o.toBank);
    }
}
