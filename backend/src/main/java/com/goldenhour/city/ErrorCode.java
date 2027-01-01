package com.goldenhour.city;

public enum ErrorCode {
    INVALID_JSON, INVALID_BODY, MISSING_FIELD, UNKNOWN_FIELD, WRONG_TYPE, INVALID_VALUE,
    MISSING_KEY, WRONG_KEY, SLOW_DOWN,
    ORGANIZERS_ONLY, TOO_MANY_RUNS,
    RUN_NOT_FOUND, BANK_NOT_FOUND, MESSAGE_NOT_FOUND, CASE_NOT_FOUND, ACCOUNT_NOT_FOUND,
    FREEZE_NOT_FOUND, ACTION_NOT_FOUND, TRANSFER_NOT_FOUND, FILE_NOT_FOUND, MESSAGE_NOT_IN_CASE,
    TOKEN_INVALID, RUN_NOT_STARTED, RUN_FINISHED, MESSAGE_IN_CASE, CASE_CLOSED, KEY_REUSED,
    BANK_NOT_CONNECTED, BANK_UNAVAILABLE, BANK_TIMEOUT,
    /** A code we do not know, or an answer without one. */
    OTHER,
    /** No answer at all: the connection failed or timed out. */
    NO_ANSWER;

    static ErrorCode of(String code) {
        for (ErrorCode value : values()) {
            if (value.name().equals(code)) {
                return value;
            }
        }
        return OTHER;
    }
}
