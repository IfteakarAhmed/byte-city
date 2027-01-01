package com.goldenhour.understand;

/** What a call is for, so that its cost can be shown per case. caseId and messageId may be null. */
public record LlmContext(String runKey, Long caseId, String messageId) {
}
