package com.goldenhour.understand;

import com.goldenhour.explain.Language;
import java.util.List;

/**
 * What one message says. It is what the customer claims, never what happened. instructions: the text tried to
 * tell us what to do. byKeywords: no model could answer. severalPayments: money left more than once.
 */
public record MessageReading(Kind kind, Language language, List<Payment> payments, boolean trickDetails,
                             boolean aboutSomeoneElse, List<String> documentIds, List<String> contradictions,
                             boolean instructions, boolean byKeywords, boolean severalPayments) {

    public enum Kind {
        THEFT, MISTAKEN_TRANSFER, DISPUTE, RELEASE_REQUEST, ACCOUNT_QUESTION, GENERAL_QUESTION, COURT_ORDER, SPAM,
        UNCLEAR
    }

    /** One payment the customer mentions. Empty strings and null are what they did not say. time is HH:MM. */
    public record Payment(String transactionId, Long amount, String time, String fromAccount, String toAccount) {
    }

    public MessageReading withKind(Kind changed) {
        return new MessageReading(changed, language, payments, trickDetails, aboutSomeoneElse, documentIds,
                contradictions, instructions, byKeywords, severalPayments);
    }
}
