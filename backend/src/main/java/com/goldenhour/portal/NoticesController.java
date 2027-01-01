package com.goldenhour.portal;

import jakarta.servlet.http.HttpServletRequest;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/notices")
class NoticesController {
    private final PortalAuth auth;
    private final JdbcClient db;

    NoticesController(PortalAuth auth, JdbcClient db) {
        this.auth = auth;
        this.db = db;
    }

    record NoticeInput(String title, String body) {
    }

    record NoticeDto(long id, String title, String body, OffsetDateTime updatedAt) {
    }

    @GetMapping
    List<NoticeDto> list(HttpServletRequest request) {
        PortalUser user = auth.requireBank(request);
        return db.sql("""
                        SELECT id, title, body, updated_at FROM notices
                        WHERE bank = ? ORDER BY updated_at DESC, id DESC""")
                .param(user.bank())
                .query((rs, i) -> new NoticeDto(rs.getLong("id"), rs.getString("title"),
                        rs.getString("body"), rs.getObject("updated_at", OffsetDateTime.class)))
                .list();
    }

    @PostMapping
    ResponseEntity<NoticeDto> create(@RequestBody NoticeInput input, HttpServletRequest request) {
        PortalUser user = auth.requireBank(request);
        String title = requireText(input == null ? null : input.title(), "Enter a title.");
        String body = requireText(input == null ? null : input.body(), "Enter notice text.");
        NoticeDto created = db.sql("""
                        INSERT INTO notices (run_key, bank, title, body, updated_at)
                        VALUES ('', ?, ?, ?, now())
                        RETURNING id, title, body, updated_at""")
                .params(user.bank(), title, body)
                .query((rs, i) -> new NoticeDto(rs.getLong("id"), rs.getString("title"),
                        rs.getString("body"), rs.getObject("updated_at", OffsetDateTime.class)))
                .single();
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{id}")
    NoticeDto update(@PathVariable("id") long id, @RequestBody NoticeInput input, HttpServletRequest request) {
        PortalUser user = auth.requireBank(request);
        String title = requireText(input == null ? null : input.title(), "Enter a title.");
        String body = requireText(input == null ? null : input.body(), "Enter notice text.");
        Optional<NoticeDto> updated = db.sql("""
                        UPDATE notices SET title = ?, body = ?, updated_at = now()
                        WHERE id = ? AND bank = ?
                        RETURNING id, title, body, updated_at""")
                .params(title, body, id, user.bank())
                .query((rs, i) -> new NoticeDto(rs.getLong("id"), rs.getString("title"),
                        rs.getString("body"), rs.getObject("updated_at", OffsetDateTime.class)))
                .optional();
        if (updated.isPresent()) {
            return updated.get();
        }
        throw notFoundOrNotAllowed(id);
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable("id") long id, HttpServletRequest request) {
        PortalUser user = auth.requireBank(request);
        int deleted = db.sql("DELETE FROM notices WHERE id = ? AND bank = ?")
                .params(id, user.bank()).update();
        if (deleted == 0) {
            throw notFoundOrNotAllowed(id);
        }
        return ResponseEntity.noContent().build();
    }

    private PortalException notFoundOrNotAllowed(long id) {
        boolean exists = db.sql("SELECT EXISTS (SELECT 1 FROM notices WHERE id = ?)")
                .param(id).query(Boolean.class).single();
        return exists
                ? new PortalException(HttpStatus.FORBIDDEN, "NOT_ALLOWED", "This notice belongs to another bank.")
                : new PortalException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Notice not found.");
    }

    private static String requireText(String value, String message) {
        if (value == null || value.trim().isEmpty()) {
            throw new PortalException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message);
        }
        return value.trim();
    }
}
