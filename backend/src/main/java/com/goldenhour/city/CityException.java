package com.goldenhour.city;

public class CityException extends RuntimeException {
    private final ErrorCode code;
    private final int status;
    private final String caseId;

    CityException(ErrorCode code, int status, String caseId) {
        super("city call failed: " + code + " (HTTP " + status + ")");
        this.code = code;
        this.status = status;
        this.caseId = caseId;
    }

    public ErrorCode code() {
        return code;
    }

    /** Set with MESSAGE_IN_CASE. */
    public String caseId() {
        return caseId;
    }

    /** The request may or may not have happened. */
    public boolean uncertain() {
        return code == ErrorCode.BANK_TIMEOUT || code == ErrorCode.NO_ANSWER
                || (status >= 500 && code != ErrorCode.BANK_UNAVAILABLE);
    }
}
