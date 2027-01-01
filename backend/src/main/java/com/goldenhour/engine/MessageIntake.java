package com.goldenhour.engine;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Optional;

/** Reads a new message and says which case it belongs to. */
public interface MessageIntake {
    /** Empty when the message only needed a reply. Safe to repeat. */
    Optional<CaseRef> receive(String runKey, JsonNode message);
}
