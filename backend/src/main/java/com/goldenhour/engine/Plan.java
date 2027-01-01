package com.goldenhour.engine;

import java.util.List;
import java.util.Optional;

/** What a case still needs. A case is closed only when it needs nothing else. */
public record Plan(List<Intent> actions, List<Note> notes, Optional<Closing> closing) {
    public static final Plan NOTHING = new Plan(List.of(), List.of(), Optional.empty());

    /** A message to the caller while the case is open. The key makes it exist once. */
    public record Note(String key, String messageId, String text) {
    }

    public record Closing(String outcome, String messageToCaller, String reportToBank, List<String> evidence) {
    }
}
