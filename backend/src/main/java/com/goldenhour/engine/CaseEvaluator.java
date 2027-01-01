package com.goldenhour.engine;

/** Decides again from saved facts after every event, timer and restart. Called with the case locked. */
public interface CaseEvaluator {
    /** What is still missing. Returning something that already exists changes nothing. */
    Plan evaluate(CaseRef ref);

    /** Writes what happened so far into the case's timeline. */
    void record(CaseRef ref);
}
