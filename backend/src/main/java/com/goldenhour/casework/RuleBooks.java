package com.goldenhour.casework;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.CityClient;
import com.goldenhour.city.CityData;
import com.goldenhour.city.CityJson;
import com.goldenhour.engine.Run;
import com.goldenhour.rules.Card;
import com.goldenhour.rules.RuleBook;
import com.goldenhour.rules.RuleChange;
import com.goldenhour.rules.RuleLibrary;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The rule book of a run: the library, and what the banks changed in that run. */
@Component
class RuleBooks {
    private final RuleBook library;
    private final JdbcClient db;
    private final CityClient city;

    RuleBooks(@Value("${library.dir}") String folder, JdbcClient db, CityClient city) throws IOException {
        Path dir = Path.of(folder);
        // Without rules we must not run, so a missing file stops the start.
        this.library = RuleLibrary.read(Files.readString(dir.resolve("rule-cards.json")),
                Files.readString(dir.resolve("documents.json")));
        this.db = db;
        this.city = city;
    }

    private record Row(String withdrawn, String document, String card) {
    }

    RuleBook of(String runKey) {
        RuleBook book = library;
        List<Row> changes = db.sql("""
                        SELECT withdrawn, document, card FROM run_rules WHERE run_key = ?
                        ORDER BY document ->> 'effective', withdrawn""")
                .param(runKey).query(Row.class).list();
        for (Row row : changes) {
            book = book.with(new RuleChange(row.withdrawn(), cards(book, row)));
        }
        return book;
    }

    /** card is filled in by whoever has read the document: one card, or a list. */
    private static List<Card> cards(RuleBook book, Row row) {
        try {
            if (row.card() != null) {
                JsonNode read = CityJson.MAPPER.readTree(row.card());
                Stream<JsonNode> all = read.isArray() ? read.valueStream() : Stream.of(read);
                return all.map(node -> CityJson.MAPPER.convertValue(node, Card.class)).toList();
            }
            JsonNode document = CityJson.MAPPER.readTree(row.document());
            return book.cardsOf(row.withdrawn()).stream().map(old -> old.replacedBy(document.path("id").asText(),
                    document.path("issuer").asText(), LocalDate.parse(document.path("effective").asText()))).toList();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("bad JSON in a rule change");
        }
    }

    /** How long a temporary freeze under this document lasts. The document may be withdrawn by now. */
    Integer temporaryMinutes(RuleBook book, String documentId) {
        return Stream.concat(book.cardsOf(documentId).stream(), library.cardsOf(documentId).stream())
                .map(Card::temporaryMinutes).filter(Objects::nonNull).findFirst().orElse(null);
    }

    /** Saves rules the city withdrew without an event that reached us. */
    void refresh(Run run) {
        List<CityData.Document> all = new ArrayList<>();
        CityData.Documents page;
        do {
            page = city.runDocuments(run.runId(), null, 50, all.size());
            all.addAll(page.documents());
        } while (page.next() != null && !page.documents().isEmpty());
        for (CityData.Document old : all) {
            if (old.withdrawnAt() == null) {
                continue;
            }
            all.stream().filter(d -> old.id().equals(d.replaces()) && d.withdrawnAt() == null).findFirst()
                    .ifPresent(d -> db.sql("""
                                    INSERT INTO run_rules (run_key, bank, withdrawn, document) VALUES (?, ?, ?, ?::jsonb)
                                    ON CONFLICT DO NOTHING""")
                            .params(run.runKey(), d.issuer(), old.id(), CityJson.MAPPER.valueToTree(d).toString()).update());
        }
    }

    /** New rules that nobody has read yet, so their limits are assumed to be the old ones. */
    List<String> unread(String runKey) {
        return db.sql("SELECT document ->> 'id' FROM run_rules WHERE run_key = ? AND card IS NULL")
                .param(runKey).query(String.class).list();
    }
}
