package com.goldenhour.decide;

import java.util.Set;

/** A theft case of another victim whose transfers we found in bank records, and the accounts on its trail. */
public record OtherReport(String victimId, Set<String> stolenRefs, Set<String> accounts) {
}
