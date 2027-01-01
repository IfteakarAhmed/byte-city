package com.goldenhour.casework;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.decide.Claim;
import com.goldenhour.decide.Story;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Until messages are read (A4): every message that names a transfer is a theft report, and an answer to
 * "how did it happen" counts as a story that fits. It cannot see a lie, a wrong number or a quarrel.
 */
@Component
class TransferRefReader implements CaseReader {

    @Override
    public Optional<Reading> read(List<JsonNode> messages, boolean howItHappened) {
        List<String> refs = messages.stream().map(m -> m.path("transfer_ref").asText(""))
                .filter(ref -> !ref.isEmpty() && !ref.equals("null")).distinct().toList();
        return refs.isEmpty() ? Optional.empty() : Optional.of(new Reading(
                new Story(Story.Kind.THEFT, howItHappened ? true : null), new Claim(null, null, null, null), refs));
    }
}
