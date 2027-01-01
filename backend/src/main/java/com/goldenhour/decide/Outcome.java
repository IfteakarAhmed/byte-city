package com.goldenhour.decide;

import com.goldenhour.trace.Trace;
import java.util.List;
import java.util.Set;

/**
 * toLookUp: accounts to read before the picture is complete. Decide again after that. mayHold: accounts where we are
 * sure enough to place a freeze and to keep it, so that a renewal is judged by the same rule as the first request.
 */
public record Outcome(Trace trace, List<Decision> decisions, Set<String> toLookUp, Set<String> mayHold) {
}
