package com.goldenhour.casework;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.decide.Ask;
import com.goldenhour.decide.Claim;
import com.goldenhour.decide.Story;
import com.goldenhour.engine.Run;
import com.goldenhour.explain.Language;
import com.goldenhour.understand.MessageReading;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Turns what the callers of one case said into one story and one claim. */
@Component
class CaseReader {
    private final Readings readings;

    CaseReader(Readings readings) {
        this.readings = readings;
    }

    /** payments are all that were mentioned. several: money left more than once. doubts are for the bank officer. */
    record Reading(Story story, Claim claim, List<MessageReading.Payment> payments, Language language,
                   List<String> doubts, boolean several) {
    }

    Reading read(Run run, long caseId, List<JsonNode> messages, Answers answers) {
        List<MessageReading> first = messages.stream().map(m -> readings.message(run, m)).toList();
        List<MessageReading> told = answers.given().stream()
                .filter(g -> g.info() == Ask.HOW_IT_HAPPENED || g.info() == Ask.TRANSACTION_ID
                        || g.info() == Ask.AMOUNT_AND_TIME)
                .filter(g -> !g.text().isBlank())
                .map(g -> readings.answer(run, caseId, messages.getFirst(), g)).toList();

        // What they said later corrects what they wrote first.
        List<MessageReading.Payment> payments = new ArrayList<>();
        told.reversed().forEach(r -> payments.addAll(r.payments()));
        payments.addAll(first.getFirst().payments());
        OffsetDateTime at = OffsetDateTime.parse(messages.getFirst().path("at").asText());

        List<String> doubts = new ArrayList<>();
        List<MessageReading> all = new ArrayList<>(first);
        all.addAll(told);
        if (all.stream().anyMatch(MessageReading::instructions)) {
            doubts.add("A message tried to give our system instructions. We did not follow them");
        }
        all.stream().flatMap(r -> r.contradictions().stream()).distinct()
                .forEach(c -> doubts.add("The caller contradicts themselves: " + c));
        if (all.stream().anyMatch(MessageReading::byKeywords)) {
            doubts.add("No model could read a message, so only its keywords were read");
        }
        return new Reading(story(first, told, answers.has(Ask.HOW_IT_HAPPENED)), claim(payments, at), payments,
                first.getFirst().language(), doubts, all.stream().anyMatch(MessageReading::severalPayments));
    }

    /**
     * A caller who says it was their own mistake is believed, and so is a quarrel about goods. An answer that only
     * sounds like a quarrel does not undo a first message that already described the trick.
     */
    static Story story(List<MessageReading> first, List<MessageReading> told, boolean howAnswered) {
        List<MessageReading> all = new ArrayList<>(first);
        all.addAll(told);
        MessageReading.Kind opening = first.getFirst().kind();
        boolean theft = all.stream().anyMatch(r -> r.kind() == MessageReading.Kind.THEFT);
        boolean tricked = opening == MessageReading.Kind.THEFT && first.getFirst().trickDetails();
        MessageReading.Kind kind = told.stream().map(MessageReading::kind).filter(k ->
                        k == MessageReading.Kind.MISTAKEN_TRANSFER || k == MessageReading.Kind.DISPUTE && !tricked)
                .findFirst().orElse(opening);
        Story.Kind story = switch (kind) {
            case MISTAKEN_TRANSFER -> Story.Kind.WRONG_NUMBER;
            case DISPUTE -> Story.Kind.DISPUTE;
            case THEFT -> Story.Kind.THEFT;
            default -> theft ? Story.Kind.THEFT : Story.Kind.UNCLEAR;
        };
        boolean trick = all.stream().anyMatch(MessageReading::trickDetails);
        boolean judged = howAnswered && told.stream().noneMatch(MessageReading::byKeywords);
        return new Story(story, trick ? Boolean.TRUE : judged ? Boolean.FALSE : null);
    }

    static Claim claim(List<MessageReading.Payment> payments, OffsetDateTime messageAt) {
        String from = TransferFinder.first(payments, MessageReading.Payment::fromAccount);
        String to = TransferFinder.first(payments, MessageReading.Payment::toAccount);
        // The same payment may be named again in an answer, so only one amount is taken as the claim.
        Long amount = payments.stream().map(MessageReading.Payment::transactionId).filter(id -> !id.isEmpty())
                .distinct().count() > 1 ? TransferFinder.total(payments) : payments.stream()
                .map(MessageReading.Payment::amount).filter(a -> a != null).findFirst().orElse(null);
        return new Claim(amount, TransferFinder.at(TransferFinder.first(payments, MessageReading.Payment::time),
                messageAt), from.isEmpty() ? null : from, to.isEmpty() ? null : to);
    }
}
