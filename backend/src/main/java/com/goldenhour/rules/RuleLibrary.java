package com.goldenhour.rules;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.goldenhour.city.CityJson;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Turns the text of library/rule-cards.json and library/documents.json into a book. Reads no files. */
public final class RuleLibrary {
    private static final ObjectMapper JSON = CityJson.MAPPER;

    private record Cards(Issuers issuersWithForce, List<Card> cards, Map<String, Map<String, Usual>> usualActivity,
                         List<RuleBook.UsualException> usualActivityExceptions) {
    }

    private record Issuers(Set<String> list) {
    }

    private record Document(String id, String issuer, Card.Kind kind) {
    }

    private RuleLibrary() {
    }

    /** The issuer and kind come from the document itself, so a card cannot claim a force it does not have. */
    public static RuleBook read(String ruleCards, String documents) throws JsonProcessingException {
        Cards file = JSON.readValue(ruleCards, Cards.class);
        Map<String, Document> byId = Arrays.stream(JSON.readValue(documents, Document[].class))
                .collect(Collectors.toMap(Document::id, d -> d));
        List<Card> cards = file.cards().stream().filter(c -> byId.containsKey(c.documentId()))
                .map(c -> c.issuedBy(byId.get(c.documentId()).issuer(), byId.get(c.documentId()).kind()))
                .toList();
        return new RuleBook(cards, file.issuersWithForce().list(), file.usualActivity(),
                file.usualActivityExceptions());
    }
}
