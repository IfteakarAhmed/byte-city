package com.goldenhour.understand;

import com.fasterxml.jackson.databind.JsonNode;

/** One question to a model. input is data from outside, system is our instruction. pdf may be null. */
public record LlmRequest(Purpose purpose, String system, String input, byte[] pdf, JsonNode schema) {

    public enum Purpose {READ_MESSAGE, SECOND_READING, READ_SOURCE, READ_ACTIVITY, READ_PDF, READ_RULE, ANSWER_QUESTION}

    @Override
    public String toString() {
        return "LlmRequest[" + purpose + "]";
    }
}
