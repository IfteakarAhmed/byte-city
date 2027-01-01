package com.goldenhour.trace;

import java.time.OffsetDateTime;

/**
 * One line of an account's transfer list. At a bank that is not connected, other is null until
 * GET /transfers/{ref} fills it in, and dealtBefore is set. At a connected bank it is the other way round.
 */
public record Entry(String ref, OffsetDateTime at, Direction direction, long amount, String other,
                    String otherBank, Boolean dealtBefore) {

    public static final String CASH = "CASH";

    public enum Direction {IN, OUT}

    public boolean in() {
        return direction == Direction.IN;
    }

    public boolean cash() {
        return CASH.equals(otherBank);
    }
}
