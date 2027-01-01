package com.goldenhour.engine;

import java.util.List;

/**
 * Decides again from saved facts after every event, timer and restart, and returns the actions that are
 * still missing. Called with the case locked. Returning an intent that already exists changes nothing.
 */
public interface CaseEvaluator {
    List<Intent> evaluate(CaseRef ref);
}
