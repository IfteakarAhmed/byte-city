package com.goldenhour.trace;

import java.time.OffsetDateTime;

/** Stolen money inside one transfer. to is CASH, or null when we cannot see where it went. */
public record Flow(String ref, String from, String to, String toBank, long stolen, OffsetDateTime at) {
}
