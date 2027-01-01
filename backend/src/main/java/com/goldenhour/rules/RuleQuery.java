package com.goldenhour.rules;

import java.time.OffsetDateTime;
import java.util.List;

/** askedBefore: this case already has a freeze on this account. at: city time when the request is sent. */
public record RuleQuery(String bank, long amount, OffsetDateTime at, List<Evidence> evidence,
                        boolean askedBefore) {
}
