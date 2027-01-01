package com.goldenhour.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.ActionType;
import java.time.OffsetDateTime;

public record Action(long id, CaseRef ref, String intentKey, ActionType type, JsonNode request,
                     String idempotencyKey, State state, String actionId, OffsetDateTime citySentAt,
                     OffsetDateTime readyAt, int attempts, boolean receivedByBank, Long checksAction, String reason,
                     JsonNode result) {

    public enum State {PLANNED, SENT, DONE, REJECTED, UNKNOWN}

    /** Wanted or sent, and not answered yet. */
    public boolean open() {
        return !finished();
    }

    public boolean finished() {
        return state == State.DONE || state == State.REJECTED;
    }
}
