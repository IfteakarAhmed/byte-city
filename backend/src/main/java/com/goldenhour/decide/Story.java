package com.goldenhour.decide;

/** What the caller told us, as read by the LLM. fitsTrick is null until the caller said how it happened. */
public record Story(Kind kind, Boolean fitsTrick) {

    public enum Kind {THEFT, WRONG_NUMBER, DISPUTE, UNCLEAR}
}
