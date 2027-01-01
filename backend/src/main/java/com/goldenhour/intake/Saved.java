package com.goldenhour.intake;

/** Published after a new event is committed. bank is set for BANK_JOINED. */
public record Saved(String runKey, String kind, String bank, boolean gap) {
}
