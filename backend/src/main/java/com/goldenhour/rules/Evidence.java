package com.goldenhour.rules;

/**
 * Evidence we hold. accountId is null when it is about the whole case. amount is set on an approval.
 * A police report belongs here only after its amount and transaction matched bank records.
 */
public record Evidence(String id, EvidenceKind kind, String accountId, Long amount) {

    public static Evidence of(String id, EvidenceKind kind, String accountId) {
        return new Evidence(id, kind, accountId, null);
    }

    public boolean about(String account) {
        return accountId == null || accountId.equals(account);
    }
}
