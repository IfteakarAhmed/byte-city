package com.goldenhour.casework;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.ActionType;
import com.goldenhour.decide.Ask;
import com.goldenhour.engine.Action;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * What the caller answered. settled are the questions that will not get a better answer. Each given answer has
 * evidence_id, text and perhaps attachments.
 */
record Answers(Set<Ask> settled, List<Given> given) {

    record Given(Ask info, JsonNode body) {
        String text() {
            return body.path("text").asText("");
        }

        String evidenceId() {
            return body.path("evidence_id").asText();
        }
    }

    static Answers of(List<Action> sent, List<JsonNode> updates) {
        Set<Ask> settled = EnumSet.noneOf(Ask.class);
        List<Given> given = new ArrayList<>();
        for (Action a : sent) {
            if (a.type() == ActionType.ASK_CALLER && a.finished()) {
                Ask info = Ask.valueOf(a.request().path("info").asText());
                String status = a.result() == null ? "NONE" : a.result().path("status").asText("NONE");
                if (!status.equals("LATER")) {
                    settled.add(info);
                }
                if (status.equals("AVAILABLE")) {
                    given.add(new Given(info, a.result()));
                }
            }
        }
        for (JsonNode update : updates) {
            Ask info = Ask.valueOf(update.path("info").asText());
            settled.add(info);
            given.add(new Given(info, update));
        }
        return new Answers(settled, given);
    }

    List<Given> to(Ask info) {
        return given.stream().filter(g -> g.info() == info).toList();
    }

    boolean has(Ask info) {
        return given.stream().anyMatch(g -> g.info() == info);
    }
}
