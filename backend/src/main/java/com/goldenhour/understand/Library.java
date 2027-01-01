package com.goldenhour.understand;

import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.CityJson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The documents that may answer a question, as they stand in one run. */
@Component
class Library {
    static final String CITY = "CITY";

    record Document(String id, String issuer, String title, LocalDate effective, String replaces, String text) {
    }

    private final Map<String, Document> documents;
    private final JdbcClient db;

    Library(@Value("${library.dir}") String folder, JdbcClient db) throws IOException {
        JsonNode all = CityJson.MAPPER.readTree(Files.readString(Path.of(folder).resolve("documents.json")));
        Map<String, Document> read = new LinkedHashMap<>();
        (all.isArray() ? all : all.path("documents")).forEach(d -> read.put(d.path("id").asText(), document(d, "text")));
        this.documents = read;
        this.db = db;
    }

    /** Rules of this bank and of the city that are in force, with the run's own rule changes. */
    List<Document> current(String runKey, String bank, LocalDate today) {
        Map<String, Document> all = new LinkedHashMap<>(documents);
        List<String> withdrawn = new ArrayList<>();
        db.sql("SELECT withdrawn, document::text AS document FROM run_rules WHERE run_key = ?").param(runKey)
                .query((rs, i) -> Map.entry(rs.getString("withdrawn"), rs.getString("document"))).list()
                .forEach(change -> {
                    withdrawn.add(change.getKey());
                    try {
                        Document added = document(CityJson.MAPPER.readTree(change.getValue()), "body");
                        all.put(added.id(), added);
                    } catch (IOException e) {
                        throw new IllegalStateException("bad JSON in a rule change");
                    }
                });
        List<Document> inForce = all.values().stream()
                .filter(d -> d.issuer().equals(bank) || d.issuer().equals(CITY))
                .filter(d -> d.effective() == null || !d.effective().isAfter(today))
                .toList();
        var replaced = inForce.stream().map(Document::replaces).filter(r -> r != null).collect(Collectors.toSet());
        return inForce.stream().filter(d -> !replaced.contains(d.id()) && !withdrawn.contains(d.id())).toList();
    }

    /** The bank's notices are read at every use, so that an edit counts at once. */
    List<String> notices(String bank) {
        return db.sql("SELECT title, body FROM notices WHERE run_key = '' AND bank IN (?, ?) ORDER BY id")
                .params(bank, CITY)
                .query((rs, i) -> rs.getString("title") + ": " + rs.getString("body")).list();
    }

    private static Document document(JsonNode d, String textField) {
        String effective = d.path("effective").asText("");
        String replaces = d.path("replaces").asText("");
        return new Document(d.path("id").asText(), d.path("issuer").asText(), d.path("title").asText(),
                effective.isEmpty() || effective.equals("null") ? null : LocalDate.parse(effective),
                replaces.isEmpty() || replaces.equals("null") ? null : replaces, d.path(textField).asText(""));
    }
}
