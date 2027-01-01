package com.goldenhour.understand;

import com.goldenhour.explain.Language;
import java.util.List;

/**
 * What one message says. It is what the customer claims, never what happened. instructions: the text tried to
 * tell us what to do. byKeywords: no model could answer. severalPayments: money left more than once. personName: the
 * other person the message is about, in Latin letters, empty when not named.
 */
public record MessageReading(Kind kind, Language language, List<Payment> payments, boolean trickDetails,
                             boolean aboutSomeoneElse, List<String> documentIds, List<String> contradictions,
                             boolean instructions, boolean byKeywords, boolean severalPayments,
                             String personName) {

    public enum Kind {
        THEFT, MISTAKEN_TRANSFER, DISPUTE, RELEASE_REQUEST, ACCOUNT_QUESTION, GENERAL_QUESTION, COURT_ORDER, SPAM,
        UNCLEAR
    }

    /** One payment the customer mentions. Empty strings and null are what they did not say. time is HH:MM. */
    public record Payment(String transactionId, Long amount, String time, String fromAccount, String toAccount) {
    }

    /** Acting on this reading alone could turn a victim away. A clear theft never needs a second look. */
    public boolean stopsUs() {
        boolean namesMoney = payments.stream().anyMatch(p -> p.amount() != null || !p.transactionId().isEmpty());
        return !byKeywords && switch (kind) {
            case MISTAKEN_TRANSFER, DISPUTE, SPAM, UNCLEAR -> true;
            case ACCOUNT_QUESTION, GENERAL_QUESTION -> namesMoney;
            case THEFT, RELEASE_REQUEST, COURT_ORDER -> false;
        };
    }

    /**
     * Two models that see different things know nothing for sure, so we ask the caller. Only what both agree on
     * counts as a trick, and an order to our system counts when either saw one.
     */
    public MessageReading comparedWith(MessageReading second) {
        if (kind == second.kind || asks() && second.asks()) {
            return this;
        }
        return new MessageReading(Kind.UNCLEAR, language, payments.isEmpty() ? second.payments : payments,
                trickDetails && second.trickDetails, aboutSomeoneElse || second.aboutSomeoneElse, documentIds,
                contradictions, instructions || second.instructions, false, severalPayments || second.severalPayments,
                personName == null || personName.isEmpty() ? second.personName : personName);
    }

    private boolean asks() {
        return kind == Kind.ACCOUNT_QUESTION || kind == Kind.GENERAL_QUESTION;
    }

    public MessageReading withKind(Kind changed) {
        return new MessageReading(changed, language, payments, trickDetails, aboutSomeoneElse, documentIds,
                contradictions, instructions, byKeywords, severalPayments, personName);
    }
}
