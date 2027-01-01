package com.goldenhour.decide;

/** The text is shown to a bank officer. */
public enum SignalKind {
    FAST_EXIT("Most of the stolen money left soon after it arrived"),
    OTHER_VICTIM("Another independent victim reported the same account"),
    FAR_ABOVE_USUAL("Money in is far above the usual range and the account's own earlier months"),
    PAID_BY_HIGH("The stolen money came from an account we already hold responsible"),
    NEVER_PAID_BEFORE("The victim never paid this account before"),
    LARGEST_IN_MONTHS("It is the victim's largest payment in months"),
    STORY_FITS_TRICK("The caller describes a takeover or a trick, with details that fit"),
    FIRST_TIME_SENDERS("Several people paid this account for the first time tonight"),
    NEW_ACCOUNT("The account is new or has almost no history"),
    SIM_OR_PHONE_WITH_FAST_EXIT("A fresh SIM or a phone shared on the trail, together with money leaving fast"),
    PAID_BEFORE("The victim has paid this account before"),
    STEADY_BUSINESS("A business with steady months and a payment of ordinary size, and the money stays"),
    REAL_AGENT("An agent with money flowing both ways and a small commission"),
    REGULAR_PATTERN("The payment fits a regular pattern in the account's history");

    private final String text;

    SignalKind(String text) {
        this.text = text;
    }

    public String text() {
        return text;
    }

    /** An account with one of these that scores Low is a bystander, and we do not follow its money. */
    boolean protects() {
        return this == PAID_BEFORE || this == STEADY_BUSINESS || this == REAL_AGENT || this == REGULAR_PATTERN;
    }
}
