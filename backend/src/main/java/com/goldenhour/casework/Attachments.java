package com.goldenhour.casework;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.goldenhour.city.CityClient;
import com.goldenhour.city.CityException;
import com.goldenhour.city.CityJson;
import com.goldenhour.engine.Run;
import com.goldenhour.understand.DocumentCheck;
import com.goldenhour.understand.DocumentFields;
import com.goldenhour.understand.DocumentReader;
import com.goldenhour.understand.LlmContext;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The PDFs a caller sent. Each is read once; what it states is compared with the records at every look. */
@Component
class Attachments {
    private static final Logger log = LoggerFactory.getLogger(Attachments.class);
    private static final int MOST_TRIES = 3;

    private final CityClient city;
    private final DocumentReader reader;
    private final JdbcClient db;

    Attachments(CityClient city, DocumentReader reader, JdbcClient db) {
        this.city = city;
        this.reader = reader;
        this.db = db;
    }

    /** Empty when we could not read it. It is tried again a few times. */
    Optional<DocumentFields> read(Run run, long caseId, String fileId) {
        JsonNode saved = db.sql("SELECT result::text FROM files_read WHERE run_key = ? AND file_id = ?")
                .params(run.runKey(), fileId).query(String.class).optional().map(CaseStore::tree)
                .orElse(CityJson.MAPPER.createObjectNode());
        try {
            if (saved.has("fields")) {
                return Optional.of(CityJson.MAPPER.treeToValue(saved.get("fields"), DocumentFields.class));
            }
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("a saved file reading does not fit");
        }
        int tries = saved.path("tries").asInt();
        if (tries >= MOST_TRIES) {
            return Optional.empty();
        }
        byte[] bytes;
        try {
            bytes = city.file(run.runId(), fileId);
        } catch (CityException e) {
            log.warn("run {} file {}: {}", run.runKey(), fileId, e.code());
            return Optional.empty();
        }
        Optional<DocumentFields> fields = reader.read(bytes, new LlmContext(run.runKey(), caseId, null));
        ObjectNode result = CityJson.MAPPER.createObjectNode();
        fields.ifPresentOrElse(f -> result.set("fields", CityJson.MAPPER.valueToTree(f)),
                () -> result.put("tries", tries + 1));
        db.sql("""
                        INSERT INTO files_read (run_key, file_id, sha256, result) VALUES (?, ?, ?, ?::jsonb)
                        ON CONFLICT (run_key, file_id) DO UPDATE SET result = excluded.result""")
                .params(run.runKey(), fileId, sha256(bytes), result.toString()).update();
        return fields;
    }

    void saveCheck(Run run, String fileId, DocumentCheck.Result check) {
        db.sql("UPDATE files_read SET result = jsonb_set(result, '{result}', to_jsonb(?::text)) "
                        + "WHERE run_key = ? AND file_id = ?")
                .params(check.name(), run.runKey(), fileId).update();
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("no SHA-256");
        }
    }
}
