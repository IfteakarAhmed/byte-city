package com.goldenhour.casework;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.decide.Claim;
import com.goldenhour.decide.Story;
import java.util.List;
import java.util.Optional;

/** Turns what the caller sent into claims. Empty when the messages are not a theft report that we can read. */
interface CaseReader {

    record Reading(Story story, Claim claim, List<String> transferRefs) {
    }

    /** howItHappened: the caller has answered that question. */
    Optional<Reading> read(List<JsonNode> messages, boolean howItHappened);
}
