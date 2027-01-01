package com.goldenhour.decide;

import java.time.OffsetDateTime;

/** The facts the caller gave. Every field is null when they did not say. */
public record Claim(Long amount, OffsetDateTime at, String fromAccount, String toAccount) {
}
