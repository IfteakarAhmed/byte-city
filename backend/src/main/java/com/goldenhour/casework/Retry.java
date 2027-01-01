package com.goldenhour.casework;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.engine.Action;
import java.util.List;
import java.util.stream.StreamSupport;

/** After a refusal we ask again only with something better, and never forever. */
final class Retry {
    private static final int MOST_REFUSALS = 4;

    private Retry() {
    }

    /** refused are the earlier refused requests of the same kind about the same thing, oldest first. */
    static boolean worthAsking(List<Action> refused, JsonNode request) {
        if (refused.isEmpty()) {
            return true;
        }
        if (refused.size() >= MOST_REFUSALS) {
            return false;
        }
        Action last = refused.getLast();
        JsonNode before = last.request();
        return switch (last.reason() == null ? "" : last.reason()) {
            case "BASIS_INVALID" -> !text(before, "basis").equals(text(request, "basis"));
            case "EVIDENCE_MISSING", "POLICE_REPORT_REQUIRED" -> hasNewEvidence(before, request, "");
            case "OVER_LIMIT" -> request.path("amount").asLong() < before.path("amount").asLong()
                    || hasNewEvidence(before, request, "AP-");
            case "WRONG_CHANNEL" -> !text(before, "channel").equals(text(request, "channel"));
            case "INSUFFICIENT_BALANCE" -> request.path("amount").asLong() < before.path("amount").asLong();
            // DUPLICATE_REQUEST and FREEZE_ENDED are answers about the freeze itself. Asking again cannot help.
            default -> false;
        };
    }

    private static boolean hasNewEvidence(JsonNode before, JsonNode request, String prefix) {
        List<String> had = ids(before);
        return ids(request).stream().anyMatch(id -> id.startsWith(prefix) && !had.contains(id));
    }

    private static List<String> ids(JsonNode request) {
        return StreamSupport.stream(request.path("evidence").spliterator(), false).map(JsonNode::asText).toList();
    }

    private static String text(JsonNode request, String field) {
        return request.path(field).asText("");
    }
}
