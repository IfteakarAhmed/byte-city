package com.goldenhour.portal;

import jakarta.servlet.http.HttpServletRequest;
import java.time.OffsetDateTime;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Rate-limits failed login attempts per email and per client IP using Postgres. */
@Component
class LoginLimiter {
    private final JdbcClient db;
    private final PortalProperties props;

    LoginLimiter(JdbcClient db, PortalProperties props) {
        this.db = db;
        this.props = props;
    }

    void checkAllowed(String email, HttpServletRequest request) {
        OffsetDateTime since = OffsetDateTime.now().minusMinutes(props.windowMinutes());
        int emailMax = props.maxAttempts();
        int ipMax = emailMax * 4;
        long emailCount = count("email:" + email, since);
        long ipCount = count("ip:" + clientIp(request), since);
        if (emailCount >= emailMax || ipCount >= ipMax) {
            throw new PortalException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS",
                    "Too many failed sign-in attempts. Please wait and try again.");
        }
    }

    void recordFailure(String email, HttpServletRequest request) {
        OffsetDateTime cutoff = OffsetDateTime.now().minusMinutes(props.windowMinutes());
        db.sql("DELETE FROM login_attempts WHERE attempted_at < ?").param(cutoff).update();
        insert("email:" + email);
        insert("ip:" + clientIp(request));
    }

    void clearEmail(String email) {
        db.sql("DELETE FROM login_attempts WHERE bucket = ?").param("email:" + email).update();
    }

    private long count(String bucket, OffsetDateTime since) {
        return db.sql("SELECT count(*) FROM login_attempts WHERE bucket = ? AND attempted_at >= ?")
                .params(bucket, since).query(Long.class).single();
    }

    private void insert(String bucket) {
        db.sql("INSERT INTO login_attempts (run_key, bucket) VALUES ('', ?)").param(bucket).update();
    }

    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            return (comma >= 0 ? forwarded.substring(0, comma) : forwarded).trim();
        }
        String addr = request.getRemoteAddr();
        return addr == null ? "unknown" : addr;
    }
}
