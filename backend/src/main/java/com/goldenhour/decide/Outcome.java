package com.goldenhour.decide;

import com.goldenhour.trace.Trace;
import java.util.List;
import java.util.Set;

/** toLookUp: accounts to read before the picture is complete. Decide again after that. */
public record Outcome(Trace trace, List<Decision> decisions, Set<String> toLookUp) {
}
