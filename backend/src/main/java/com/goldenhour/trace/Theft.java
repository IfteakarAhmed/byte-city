package com.goldenhour.trace;

import java.time.OffsetDateTime;

/** A transfer in bank records that took the victim's money. */
public record Theft(String ref, OffsetDateTime at, long amount, String fromAccount, String toAccount,
                    String toBank) {
}
