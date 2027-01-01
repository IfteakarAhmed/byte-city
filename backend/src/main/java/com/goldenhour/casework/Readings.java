package com.goldenhour.casework;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.CityJson;
import com.goldenhour.engine.Run;
import com.goldenhour.understand.AnswerReader;
import com.goldenhour.understand.LlmContext;
import com.goldenhour.understand.MessageReader;
import com.goldenhour.understand.MessageReading;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Each text is read once. What was read is a saved fact, so a restart reads nothing again. */
@Component
class Readings {
    private final JdbcClient db;
    private final MessageReader messages;
    private final AnswerReader answers;

    Readings(JdbcClient db, MessageReader messages, AnswerReader answers) {
        this.db = db;
        this.messages = messages;
        this.answers = answers;
    }

    private record Activity(List<AnswerReader.Payment> payments) {
    }

    MessageReading message(Run run, JsonNode message) {
        String id = message.path("id").asText();
        return once(run, "MSG:" + id, MessageReading.class, () -> read(run, id, message.path("bank").asText(),
                message.path("text").asText(), OffsetDateTime.parse(message.path("at").asText()).toLocalDate()));
    }

    /** When two models were asked, what each of them read is saved beside the result. */
    private MessageReading read(Run run, String id, String bank, String text, LocalDate day) {
        MessageReading first = messages.read(bank, text, day, context(run, null, id));
        if (!first.stopsUs()) {
            return first;
        }
        return messages.readAgain(bank, text, day, context(run, null, id)).map(second -> {
            once(run, "FIRST:" + id, MessageReading.class, () -> first);
            once(run, "SECOND:" + id, MessageReading.class, () -> second);
            return first.comparedWith(second);
        }).orElse(first);
    }

    /** An answer in the caller's words, such as how it happened or which payment it was. */
    MessageReading answer(Run run, Long caseId, JsonNode message, Answers.Given given) {
        return once(run, "ANSWER:" + given.evidenceId(), MessageReading.class, () -> messages.read(
                message.path("bank").asText(), given.text(),
                OffsetDateTime.parse(message.path("at").asText()).toLocalDate(),
                context(run, caseId, message.path("id").asText())));
    }

    AnswerReader.Source source(Run run, long caseId, Answers.Given given) {
        return once(run, "SOURCE:" + given.evidenceId(), AnswerReader.Source.class,
                () -> answers.source(given.text(), context(run, caseId, null)));
    }

    List<AnswerReader.Payment> activity(Run run, long caseId, Answers.Given given) {
        return once(run, "ACTIVITY:" + given.evidenceId(), Activity.class,
                () -> new Activity(answers.activity(given.text(), context(run, caseId, null)))).payments();
    }

    private static LlmContext context(Run run, Long caseId, String messageId) {
        return new LlmContext(run.runKey(), caseId, messageId);
    }

    private <T> T once(Run run, String ref, Class<T> type, Supplier<T> read) {
        var saved = db.sql("SELECT result::text FROM readings WHERE run_key = ? AND ref = ?")
                .params(run.runKey(), ref).query(String.class).optional();
        try {
            if (saved.isPresent()) {
                return CityJson.MAPPER.readValue(saved.get(), type);
            }
            T fresh = read.get();
            db.sql("INSERT INTO readings (run_key, ref, result) VALUES (?, ?, ?::jsonb) ON CONFLICT DO NOTHING")
                    .params(run.runKey(), ref, CityJson.MAPPER.writeValueAsString(fresh)).update();
            return fresh;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("a saved reading does not fit " + type.getSimpleName());
        }
    }
}
