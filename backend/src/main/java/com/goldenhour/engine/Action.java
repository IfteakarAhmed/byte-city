package com.goldenhour.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.ActionType;
import java.time.OffsetDateTime;

public record Action(long id, CaseRef ref, String intentKey, ActionType type, JsonNode request,
                     String idempotencyKey, State state, String actionId, OffsetDateTime citySentAt,
                     int attempts, boolean receivedByBank, Long checksAction, JsonNode result) {

    public enum State {PLANNED, SENT, DONE, REJECTED, UNKNOWN}

    public boolean finished() {
        return state == State.DONE || state == State.REJECTED;
    }
}
