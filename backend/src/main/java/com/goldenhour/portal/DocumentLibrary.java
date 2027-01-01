package com.goldenhour.portal;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.CityJson;
import com.goldenhour.rules.Card;
import com.goldenhour.rules.CityTime;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Read-only view of bank and City Banking Office documents, reflecting run rule changes. */
@Component
class DocumentLibrary {
    private record RawDoc(String id, String issuer, String kind, String title, LocalDate issued,
                          LocalDate effective, String replaces, String text) {
    }

    private record RawCards(Issuers issuersWithForce, List<Card> cards) {
        private record Issuers(Set<String> list) {
        }
    }

    private record RunRuleRow(String withdrawn, String document, String card) {
    }

    record View(String id, String issuer, String title, String kind, String issued, String effective,
                String state, boolean usedForFreezes, String text) {
    }

    private final List<RawDoc> baseDocs;
    private final Set<String> issuersWithForce;
    private final Set<String> baseCardDocIds;
    private final JdbcClient db;

    DocumentLibrary(@Value("${library.dir}") String folder, JdbcClient db) throws IOException {
        Path dir = Path.of(folder);
        String docsJson = Files.readString(dir.resolve("documents.json"));
        String cardsJson = Files.readString(dir.resolve("rule-cards.json"));
        this.baseDocs = List.of(CityJson.MAPPER.readValue(docsJson, RawDoc[].class));
        RawCards rawCards = CityJson.MAPPER.readValue(cardsJson, RawCards.class);
        this.issuersWithForce = Set.copyOf(rawCards.issuersWithForce().list());
        Set<String> freezeIds = new HashSet<>();
        for (Card c : rawCards.cards()) {
            freezeIds.add(c.documentId());
            if (c.nightChannel() != null && c.nightChannel().source() != null) {
                freezeIds.add(c.nightChannel().source());
            }
        }
        this.baseCardDocIds = Set.copyOf(freezeIds);
        this.db = db;
    }

    List<View> all(RunLookup.Row run) {
        LocalDate today = run != null && run.cityNow() != null ? CityTime.date(run.cityNow()) : LocalDate.now();
        Map<String, RawDoc> byId = new LinkedHashMap<>();
        baseDocs.forEach(d -> byId.put(d.id(), d));

        Set<String> withdrawn = new HashSet<>();
        Set<String> freezeDocIds = new HashSet<>(baseCardDocIds);
        if (run != null) {
            List<RunRuleRow> rows = db.sql("""
                            SELECT withdrawn, document, card FROM run_rules WHERE run_key = ?
                            ORDER BY document ->> 'effective', withdrawn""")
                    .param(run.runKey()).query(RunRuleRow.class).list();
            for (RunRuleRow r : rows) {
                withdrawn.add(r.withdrawn());
                RawDoc added = fromRunRule(r.document());
                if (added != null) {
                    byId.put(added.id(), added);
                    freezeDocIds.add(added.id());
                }
            }
        }

        // A valid-issuer document that is effective today replaces the document in its `replaces` field.
        Set<String> replaced = new HashSet<>(withdrawn);
        for (RawDoc d : byId.values()) {
            if (d.replaces() != null && issuersWithForce.contains(d.issuer())
                    && (d.effective() == null || !d.effective().isAfter(today))) {
                replaced.add(d.replaces());
            }
        }

        List<View> views = new ArrayList<>();
        for (RawDoc d : byId.values()) {
            String state = state(d, today, replaced);
            boolean usedForFreezes = "IN_FORCE".equals(state) && freezeDocIds.contains(d.id());
            views.add(new View(d.id(), d.issuer(), d.title(), d.kind(),
                    d.issued() == null ? "" : d.issued().toString(),
                    d.effective() == null ? "" : d.effective().toString(),
                    state, usedForFreezes, d.text() == null ? "" : d.text()));
        }
        views.sort(Comparator.comparing(View::usedForFreezes).reversed()
                .thenComparing((View v) -> "IN_FORCE".equals(v.state())).reversed()
                .thenComparing(View::id));
        return views;
    }

    Optional<View> find(String id, RunLookup.Row run) {
        return all(run).stream().filter(v -> v.id().equals(id)).findFirst();
    }

    boolean visibleTo(View doc, PortalUser user) {
        if (user.isAdmin()) {
            return true;
        }
        String issuer = doc.issuer();
        // A bank sees its own documents, City Banking Office's, and non-bank (NO_FORCE) notices, never another bank's.
        return user.bank().equals(issuer) || "CITY".equals(issuer) || !Banks.isKnown(issuer);
    }

    String titleOf(String documentId, String runKey) {
        if (documentId == null) {
            return null;
        }
        for (RawDoc d : baseDocs) {
            if (documentId.equals(d.id())) {
                return d.title();
            }
        }
        if (runKey != null) {
            Optional<String> fromRun = db.sql("""
                            SELECT document ->> 'title' FROM run_rules
                            WHERE run_key = ? AND document ->> 'id' = ? LIMIT 1""")
                    .params(runKey, documentId).query(String.class).optional();
            if (fromRun.isPresent()) {
                return fromRun.get();
            }
        }
        return documentId;
    }

    private String state(RawDoc d, LocalDate today, Set<String> replaced) {
        if (!issuersWithForce.contains(d.issuer())) {
            return "NO_FORCE";
        }
        if (d.effective() != null && d.effective().isAfter(today)) {
            return "NOT_YET";
        }
        if (replaced.contains(d.id())) {
            return "REPLACED";
        }
        return "IN_FORCE";
    }

    private static RawDoc fromRunRule(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonNode n = CityJson.MAPPER.readTree(json);
            String id = n.path("id").asText("");
            if (id.isEmpty()) {
                return null;
            }
            String kind = n.path("kind").asText("");
            if (kind.isEmpty()) {
                kind = id.contains("-M") ? "MANUAL" : id.contains("-N") ? "NOTICE" : "CIRCULAR";
            }
            String issued = n.path("issued").asText("");
            String effective = n.path("effective").asText("");
            String text = n.hasNonNull("text") ? n.path("text").asText("") : n.path("body").asText("");
            return new RawDoc(id, n.path("issuer").asText(""), kind, n.path("title").asText(id),
                    issued.isEmpty() ? null : LocalDate.parse(issued),
                    effective.isEmpty() ? null : LocalDate.parse(effective),
                    n.path("replaces").asText(null), text);
        } catch (IOException e) {
            return null;
        }
    }
}
