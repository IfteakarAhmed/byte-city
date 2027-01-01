package com.goldenhour.portal;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Database-backed session cookies (HttpOnly, SameSite=Lax). Survives backend restarts. */
@Component
class Sessions {
    static final String COOKIE_NAME = "portal_session";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcClient db;
    private final PortalProperties props;

    Sessions(JdbcClient db, PortalProperties props) {
        this.db = db;
        this.props = props;
    }

    void create(long userId, HttpServletRequest request, HttpServletResponse response) {
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        String hash = sha256(token);
        Duration lifetime = Duration.ofDays(props.sessionLifetimeDays());
        OffsetDateTime expires = OffsetDateTime.now().plus(lifetime);
        db.sql("INSERT INTO portal_sessions (token_hash, run_key, user_id, expires_at) VALUES (?, '', ?, ?)")
                .params(hash, userId, expires).update();
        ResponseCookie cookie = ResponseCookie.from(COOKIE_NAME, token)
                .httpOnly(true)
                .sameSite("Lax")
                .secure(isHttps(request))
                .path("/")
                .maxAge(lifetime)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    Optional<PortalUser> current(HttpServletRequest request) {
        String token = readCookie(request);
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String hash = sha256(token);
        Optional<PortalUser> user = db.sql("""
                        SELECT u.id, u.role, u.bank, u.name, u.email, u.status
                        FROM portal_sessions s JOIN users u ON u.id = s.user_id
                        WHERE s.token_hash = ? AND s.expires_at > now()""")
                .param(hash)
                .query((rs, i) -> new PortalUser(rs.getLong("id"), rs.getString("role"), rs.getString("bank"),
                        rs.getString("name"), rs.getString("email"), rs.getString("status")))
                .optional();
        if (user.isPresent()) {
            db.sql("UPDATE portal_sessions SET last_seen_at = now() WHERE token_hash = ?").param(hash).update();
        }
        return user;
    }

    void destroy(HttpServletRequest request, HttpServletResponse response) {
        String token = readCookie(request);
        if (token != null && !token.isBlank()) {
            db.sql("DELETE FROM portal_sessions WHERE token_hash = ?").param(sha256(token)).update();
        }
        ResponseCookie cleared = ResponseCookie.from(COOKIE_NAME, "")
                .httpOnly(true)
                .sameSite("Lax")
                .secure(isHttps(request))
                .path("/")
                .maxAge(0)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cleared.toString());
    }

    private static String readCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie c : cookies) {
            if (COOKIE_NAME.equals(c.getName())) {
                return c.getValue();
            }
        }
        return null;
    }

    private static boolean isHttps(HttpServletRequest request) {
        return request.isSecure() || "https".equalsIgnoreCase(request.getHeader("X-Forwarded-Proto"));
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
