package com.goldenhour.understand;

import java.util.List;

/** What an attached file states. Empty strings are what it does not state. */
public record DocumentFields(Type type, List<String> transactionIds, List<Long> amounts, String fromAccount,
                             String toAccount, boolean instructions) {

    public enum Type {POLICE_REPORT, PAYMENT_PROOF, COURT_ORDER, OTHER}
}
