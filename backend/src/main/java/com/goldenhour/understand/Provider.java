package com.goldenhour.understand;

import com.fasterxml.jackson.databind.JsonNode;

/** One company's API. */
interface Provider {

    record Reply(JsonNode json, int tokensIn, int tokensOut) {
    }

    enum Failure {RATE_LIMITED, DAILY_LIMIT, TRANSIENT, REFUSED}

    /** The message never carries text from the request or the answer. */
    class Failed extends Exception {
        final Failure failure;
        final int tokensIn;
        final int tokensOut;

        Failed(Failure failure, String what) {
            this(failure, what, 0, 0);
        }

        Failed(Failure failure, String what, int tokensIn, int tokensOut) {
            super(what);
            this.failure = failure;
            this.tokensIn = tokensIn;
            this.tokensOut = tokensOut;
        }
    }

    String name();

    Reply call(String model, LlmRequest request, String thinking) throws Failed;
}
