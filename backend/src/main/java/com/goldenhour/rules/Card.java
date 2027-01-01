package com.goldenhour.rules;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** What one document says about one action. A null field means the document does not say. */
public record Card(String documentId, String issuer, Kind kind, String bank, Action action,
                   List<EvidenceKind> requiredEvidence, LocalDate effective, String quote, Long maxPerRequest,
                   Long approvalOver, Long fileRequiredOver, EvidenceKind fileType, Boolean splitAllowed,
                   Boolean secondRequestSameCase, Integer temporaryMinutes, NightChannel nightChannel) {

    public enum Action {FREEZE, CONFIRM, RELEASE}

    public enum Kind {MANUAL, NOTICE, CIRCULAR}

    /** source is the document that asks for the channel. It can differ from the card's own document. */
    public record NightChannel(LocalTime from, LocalTime to, String value, String source) {

        boolean covers(LocalTime time) {
            return from.isAfter(to)
                    ? !time.isBefore(from) || time.isBefore(to)
                    : !time.isBefore(from) && time.isBefore(to);
        }
    }

    public boolean temporary() {
        return temporaryMinutes != null;
    }

    boolean sameRuleAs(Card other) {
        return documentId.equals(other.documentId) && action == other.action;
    }

    Card issuedBy(String newIssuer, Kind newKind) {
        return new Card(documentId, newIssuer, newKind, bank, action, requiredEvidence, effective, quote,
                maxPerRequest, approvalOver, fileRequiredOver, fileType, splitAllowed, secondRequestSameCase,
                temporaryMinutes, nightChannel);
    }

    /** What we assume of a new document until it has been read: the old limits under the new name. */
    public Card replacedBy(String newDocument, String newIssuer, LocalDate newEffective) {
        return new Card(newDocument, newIssuer, kind, bank, action, requiredEvidence, newEffective, null,
                maxPerRequest, approvalOver, fileRequiredOver, fileType, splitAllowed, secondRequestSameCase,
                temporaryMinutes, nightChannel);
    }

    Card withNightChannel(NightChannel channel) {
        return new Card(documentId, issuer, kind, bank, action, requiredEvidence, effective, quote,
                maxPerRequest, approvalOver, fileRequiredOver, fileType, splitAllowed, secondRequestSameCase,
                temporaryMinutes, channel);
    }
}
