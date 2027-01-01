package com.goldenhour.engine;

/** Reads a newly received rule document and saves its cards before cases are re-evaluated. */
public interface RuleIntake {
    /** Reads the replacement document for withdrawn in runKey, if not yet read. Safe to repeat. */
    void read(String runKey, String withdrawn);
}
