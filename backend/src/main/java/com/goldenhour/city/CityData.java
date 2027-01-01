package com.goldenhour.city;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/** Answers of the city API. */
public final class CityData {
    private CityData() {
    }

    public record RunId(String runId) {
    }

    public record Stopped(String runId, String status) {
    }

    public record Connected(String bank, boolean connected) {
    }

    public record Run(String runId, String status, OffsetDateTime at, OffsetDateTime endsAt,
                      List<String> messages, List<Case> cases) {
    }

    public record Case(String caseId, OffsetDateTime openedAt, OffsetDateTime closedAt, String outcome,
                       List<String> messageIds, List<String> actionIds, List<String> freezeIds) {
    }

    public record CaseId(String caseId) {
    }

    public record MessageId(String messageId) {
    }

    public record Closed(String caseId, String outcome) {
    }

    public record Inbox(List<JsonNode> events) {
    }

    public record Started(String actionId, OffsetDateTime readyAt) {
    }

    /** The shape of result depends on type; it is null until the action finishes. */
    public record Action(String actionId, String caseId, ActionType type, OffsetDateTime startedAt,
                         OffsetDateTime readyAt, JsonNode result) {
    }

    public record Freeze(String freezeId, String accountId, long amount, String kind, String basis, String status) {
    }

    public record Month(String month, long in, long out, int count) {
    }

    /** view FULL has the owner fields and freezes; view LIMITED has only ownFreezes. */
    public record Account(String accountId, String bank, String view, String type, LocalDate opened,
                          List<Month> monthly, String customerId, String owner, String phone, String simChanged,
                          Long balance, List<Freeze> freezes, List<Freeze> ownFreezes) {
        public List<Freeze> visibleFreezes() {
            List<Freeze> shown = freezes != null ? freezes : ownFreezes;
            return shown != null ? shown : List.of();
        }

        @Override
        public String toString() {
            return "Account[" + accountId + "]";
        }
    }

    public record AccountTransfer(String ref, OffsetDateTime at, String dir, long amount, String otherBank,
                                  String other, String memo, Boolean dealtBefore) {
    }

    public record AccountTransfers(String accountId, List<AccountTransfer> transfers) {
    }

    public record Transfer(String ref, OffsetDateTime at, long amount, String memo, String fromAccount,
                           String fromBank, String toAccount, String toBank) {
    }

    public record Attachment(String id, String name, String contentType, String url) {
    }

    public record Document(String id, String issuer, String title, LocalDate issued, LocalDate effective,
                           String replaces, String body, Attachment attachment, OffsetDateTime withdrawnAt) {
    }

    public record Documents(int total, int limit, int offset, String next, List<Document> documents) {
    }
}
