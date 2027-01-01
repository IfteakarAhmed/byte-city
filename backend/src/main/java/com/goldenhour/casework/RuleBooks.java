package com.goldenhour.casework;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.CityClient;
import com.goldenhour.city.CityData;
import com.goldenhour.city.CityException;
import com.goldenhour.city.CityJson;
import com.goldenhour.engine.RuleIntake;
import com.goldenhour.engine.Run;
import com.goldenhour.engine.Runs;
import com.goldenhour.explain.Words;
import com.goldenhour.rules.Card;
import com.goldenhour.rules.EvidenceKind;
import com.goldenhour.rules.RuleBook;
import com.goldenhour.rules.RuleChange;
import com.goldenhour.rules.RuleLibrary;
import com.goldenhour.understand.LlmContext;
import com.goldenhour.understand.RuleCardReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The rule book of a run: the library, and what the banks changed in that run. */
@Component
class RuleBooks implements RuleIntake {
    private static final Logger log = LoggerFactory.getLogger(RuleBooks.class);

    private final RuleBook library;
    private final JdbcClient db;
    private final CityClient city;
    private final Runs runs;
    private final RuleCardReader reader;

    RuleBooks(@Value("${library.dir}") String folder, JdbcClient db, CityClient city, Runs runs,
              RuleCardReader reader) throws IOException {
        Path dir = Path.of(folder);
        // Without rules we must not run, so a missing file stops the start.
        this.library = RuleLibrary.read(Files.readString(dir.resolve("rule-cards.json")),
                Files.readString(dir.resolve("documents.json")));
        this.db = db;
        this.city = city;
        this.runs = runs;
        this.reader = reader;
    }

    private record Row(String bank, String withdrawn, String document, String card) {
    }

    RuleBook of(String runKey) {
        return ofUpTo(runKey, null);
    }

    private RuleBook ofUpTo(String runKey, String stopBeforeWithdrawn) {
        RuleBook book = library;
        List<Row> changes = db.sql("""
                        SELECT bank, withdrawn, document, card FROM run_rules WHERE run_key = ?
                        ORDER BY document ->> 'effective', withdrawn""")
                .param(runKey).query(Row.class).list();
        for (Row row : changes) {
            if (stopBeforeWithdrawn != null && stopBeforeWithdrawn.equals(row.withdrawn())) {
                break;
            }
            JsonNode doc = tree(row.document());
            if (!library.hasAuthority(doc.path("issuer").asText(null), row.bank())) {
                continue;
            }
            book = book.with(new RuleChange(row.withdrawn(), cards(book, row, doc)));
        }
        return book;
    }

    @Override
    public void read(String runKey, String withdrawn) {
        read(runs.get(runKey), withdrawn);
    }

    /** Reads the replacement document once via LlmClient and saves validated cards to run_rules.card. */
    void read(Run run, String withdrawn) {
        Optional<Row> found = db.sql("""
                        SELECT bank, withdrawn, document, card FROM run_rules
                        WHERE run_key = ? AND withdrawn = ?""")
                .params(run.runKey(), withdrawn).query(Row.class).optional();
        if (found.isEmpty() || found.get().card() != null) {
            return;
        }
        Row row = found.get();
        JsonNode doc = tree(row.document());
        String docId = doc.path("id").asText("");
        String issuer = doc.path("issuer").asText("");
        if (!library.hasAuthority(issuer, row.bank())) {
            log.warn("run {} rule {}: ignored document from unauthorized issuer", run.runKey(), docId);
            return;
        }
        String effectiveText = doc.path("effective").asText("");
        if (docId.isEmpty() || effectiveText.isEmpty()) {
            return;
        }
        LocalDate effective = LocalDate.parse(effectiveText);
        String title = doc.path("title").asText(docId);
        String body = doc.path("body").asText("");
        byte[] pdf = null;
        if (body.isBlank()) {
            String fileId = doc.path("attachment").path("id").asText("");
            if (!fileId.isEmpty()) {
                try {
                    pdf = city.file(run.runId(), fileId);
                } catch (CityException e) {
                    log.warn("run {} rule {}: attachment {} not read, {}", run.runKey(), docId, fileId, e.code());
                    return;
                }
            }
        }
        List<Card> oldCards = ofUpTo(run.runKey(), withdrawn).cardsOf(withdrawn);
        Card.Kind kind = inferKind(doc, docId, title, oldCards);
        var input = new RuleCardReader.DocumentInput(docId, issuer, row.bank(), kind, effective, title, body, pdf);
        Optional<List<Card>> parsed = reader.read(input, oldCards, new LlmContext(run.runKey(), null, null));
        if (parsed.isEmpty()) {
            return;
        }
        try {
            String json = CityJson.MAPPER.writeValueAsString(parsed.get());
            db.sql("UPDATE run_rules SET card = ?::jsonb WHERE run_key = ? AND withdrawn = ? AND card IS NULL")
                    .params(json, run.runKey(), withdrawn).update();
            log.info("run {} rule {}: saved {} cards", run.runKey(), docId, parsed.get().size());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot write rule cards");
        }
    }

    /** card is filled in by whoever has read the document: one card, or a list. */
    private static List<Card> cards(RuleBook book, Row row, JsonNode document) {
        try {
            if (row.card() != null) {
                JsonNode read = CityJson.MAPPER.readTree(row.card());
                Stream<JsonNode> all = read.isArray() ? read.valueStream() : Stream.of(read);
                return all.map(node -> CityJson.MAPPER.convertValue(node, Card.class)).toList();
            }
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

    /** Saves rules the city withdrew without an event that reached us, and reads each new one once. */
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
                    .ifPresent(d -> {
                        String bank = old.issuer() != null ? old.issuer() : d.issuer();
                        int inserted = db.sql("""
                                        INSERT INTO run_rules (run_key, bank, withdrawn, document)
                                        VALUES (?, ?, ?, ?::jsonb)
                                        ON CONFLICT DO NOTHING""")
                                .params(run.runKey(), bank, old.id(), CityJson.MAPPER.valueToTree(d).toString())
                                .update();
                        if (inserted == 1) {
                            read(run, old.id());
                        }
                    });
        }
    }

    /** New authoritative rules that nobody has read yet, so their limits are assumed to be the old ones. */
    List<String> unread(String runKey) {
        return db.sql("SELECT bank, withdrawn, document, card FROM run_rules WHERE run_key = ? AND card IS NULL")
                .param(runKey).query(Row.class).list().stream()
                .filter(row -> library.hasAuthority(tree(row.document()).path("issuer").asText(null), row.bank()))
                .map(row -> tree(row.document()).path("id").asText())
                .toList();
    }

    /** One sentence describing what changed in this rule, with the verbatim quote, for the case timeline. */
    String describeChange(String runKey, String withdrawn) {
        Optional<Row> found = db.sql("""
                        SELECT bank, withdrawn, document, card FROM run_rules
                        WHERE run_key = ? AND withdrawn = ?""")
                .params(runKey, withdrawn).query(Row.class).optional();
        if (found.isEmpty()) {
            return "Our freeze must be confirmed under the new rule";
        }
        Row row = found.get();
        JsonNode doc = tree(row.document());
        String issuer = doc.path("issuer").asText("");
        if (!library.hasAuthority(issuer, row.bank())) {
            return "Issued without authority; the previous rule remains in force";
        }
        if (row.card() == null) {
            return "Our freeze must be confirmed under the new rule";
        }
        RuleBook before = ofUpTo(runKey, withdrawn);
        List<Card> oldCards = before.cardsOf(withdrawn);
        List<Card> newCards = cards(before, row, doc);

        List<String> changes = new ArrayList<>();
        String quote = null;
        for (Card next : newCards) {
            Card prev = matchOld(oldCards, next);
            List<String> cardDiffs = diff(prev, next);
            if (!cardDiffs.isEmpty()) {
                changes.addAll(cardDiffs);
                if (quote == null && next.quote() != null && !next.quote().isBlank()) {
                    quote = next.quote();
                }
            }
        }
        if (quote == null) {
            quote = newCards.stream().map(Card::quote).filter(q -> q != null && !q.isBlank()).findFirst().orElse(null);
        }
        String summary = changes.isEmpty()
                ? "Our freeze must be confirmed under the new rule"
                : capitalize(String.join("; ", changes));
        return quote == null ? summary : summary + ": \"" + quote + "\"";
    }

    private static List<String> diff(Card prev, Card next) {
        List<String> out = new ArrayList<>();
        String label = actionLabel(next.action());
        if (prev == null || !Objects.equals(prev.maxPerRequest(), next.maxPerRequest())) {
            if (next.maxPerRequest() != null) {
                out.add("limit per request is now " + Words.tk(next.maxPerRequest()));
            } else if (prev != null && prev.maxPerRequest() != null) {
                out.add("per-request limit was removed");
            }
        }
        if (prev == null || !Objects.equals(prev.approvalOver(), next.approvalOver())) {
            if (next.approvalOver() != null) {
                out.add("approval is required above " + Words.tk(next.approvalOver()));
            } else if (prev != null && prev.approvalOver() != null) {
                out.add("approval threshold was removed");
            }
        }
        if (prev == null || !Objects.equals(prev.fileRequiredOver(), next.fileRequiredOver())) {
            if (next.fileRequiredOver() != null) {
                out.add("police report is required above " + Words.tk(next.fileRequiredOver()));
            } else if (prev != null && prev.fileRequiredOver() != null) {
                out.add("police report threshold was removed");
            }
        }
        if (prev == null || !Objects.equals(prev.temporaryMinutes(), next.temporaryMinutes())) {
            if (next.temporaryMinutes() != null) {
                out.add("temporary freezes now last " + next.temporaryMinutes() + " minutes");
            } else if (prev != null && prev.temporaryMinutes() != null) {
                out.add("freezes are now permanent");
            }
        }
        List<EvidenceKind> prevEv = prev == null ? List.of() : prev.requiredEvidence();
        List<EvidenceKind> nextEv = next.requiredEvidence() == null ? List.of() : next.requiredEvidence();
        if (prev == null && !nextEv.isEmpty() || prev != null && !prevEv.equals(nextEv)) {
            if (!nextEv.isEmpty()) {
                out.add(label + " now requires " + Report.list(nextEv));
            }
        }
        if (prev != null && !Objects.equals(prev.splitAllowed(), next.splitAllowed()) && next.splitAllowed() != null) {
            out.add(next.splitAllowed() ? "splitting requests is allowed" : "splitting requests is not allowed");
        }
        if (prev != null && !Objects.equals(prev.secondRequestSameCase(), next.secondRequestSameCase())
                && next.secondRequestSameCase() != null) {
            out.add(next.secondRequestSameCase()
                    ? "multiple requests per case are allowed"
                    : "only one request per account in a case is allowed");
        }
        if (prev == null || !Objects.equals(prev.nightChannel(), next.nightChannel())) {
            if (next.nightChannel() != null) {
                out.add("night desk (" + next.nightChannel().from() + "–" + next.nightChannel().to() + ") applies");
            } else if (prev != null && prev.nightChannel() != null) {
                out.add("night desk requirement was removed");
            }
        }
        return out;
    }

    private static Card matchOld(List<Card> oldCards, Card next) {
        if (oldCards == null || oldCards.isEmpty()) {
            return null;
        }
        if (next.action() == Card.Action.FREEZE) {
            Optional<Card> exact = oldCards.stream()
                    .filter(c -> c.action() == Card.Action.FREEZE && c.temporary() == next.temporary()).findFirst();
            if (exact.isPresent()) {
                return exact.get();
            }
        }
        return oldCards.stream().filter(c -> c.action() == next.action()).findFirst().orElse(null);
    }

    private static String actionLabel(Card.Action action) {
        return switch (action) {
            case FREEZE -> "freeze";
            case CONFIRM -> "confirming a freeze";
            case RELEASE -> "releasing a freeze";
        };
    }

    private static String capitalize(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static Card.Kind inferKind(JsonNode doc, String id, String title, List<Card> oldCards) {
        String explicit = doc.path("kind").asText("");
        if (!explicit.isEmpty()) {
            try {
                return Card.Kind.valueOf(explicit.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
            }
        }
        String upperId = id.toUpperCase(Locale.ROOT);
        String lowerTitle = title.toLowerCase(Locale.ROOT);
        if (upperId.contains("-C") || lowerTitle.contains("circular")) {
            return Card.Kind.CIRCULAR;
        }
        if (upperId.contains("-M") || lowerTitle.contains("manual")) {
            return Card.Kind.MANUAL;
        }
        if (upperId.contains("-N") || upperId.startsWith("CN-") || lowerTitle.contains("notice")) {
            return Card.Kind.NOTICE;
        }
        return oldCards.isEmpty() ? Card.Kind.CIRCULAR : oldCards.getFirst().kind();
    }

    private static JsonNode tree(String json) {
        try {
            return CityJson.MAPPER.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("bad JSON in a rule change");
        }
    }
}
