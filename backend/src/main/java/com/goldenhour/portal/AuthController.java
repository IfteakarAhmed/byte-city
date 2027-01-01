package com.goldenhour.portal;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Locale;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
class AuthController {
    private static final int MIN_PASSWORD = 6;

    private final JdbcClient db;
    private final Sessions sessions;
    private final LoginLimiter limiter;
    private final PortalAuth auth;

    AuthController(JdbcClient db, Sessions sessions, LoginLimiter limiter, PortalAuth auth) {
        this.db = db;
        this.sessions = sessions;
        this.limiter = limiter;
        this.auth = auth;
    }

    record SignupRequest(String bank, String name, String email, String password) {
    }

    record LoginRequest(String email, String password) {
    }

    private record StoredUser(long id, String role, String bank, String name, String email, String passwordHash,
                              String status) {
        PortalUser toUser() {
            return new PortalUser(id, role, bank, name, email, status);
        }
    }

    @PostMapping("/signup")
    ResponseEntity<Me> signup(@RequestBody SignupRequest body, HttpServletRequest request,
                              HttpServletResponse response) {
        String bank = body == null || body.bank() == null ? "" : body.bank().trim().toUpperCase(Locale.ROOT);
        String name = body == null || body.name() == null ? "" : body.name().trim();
        String email = normalizeEmail(body == null ? null : body.email());
        String password = body == null ? null : body.password();

        if (!Banks.isKnown(bank)) {
            throw new PortalException(HttpStatus.BAD_REQUEST, "INVALID_BANK", "Choose a valid Byte City bank.");
        }
        if (name.isEmpty()) {
            throw new PortalException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Enter your name.");
        }
        if (email.isEmpty() || !email.contains("@")) {
            throw new PortalException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Enter a valid email address.");
        }
        if (password == null || password.length() < MIN_PASSWORD) {
            throw new PortalException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST",
                    "Password must be at least " + MIN_PASSWORD + " characters.");
        }

        String hash = Passwords.hash(password);
        long userId;
        try {
            userId = db.sql("""
                            INSERT INTO users (run_key, role, bank, name, email, password_hash, status)
                            VALUES ('', 'BANK', ?, ?, ?, ?, 'PENDING')
                            RETURNING id""")
                    .params(bank, name, email, hash).query(Long.class).single();
        } catch (DataIntegrityViolationException e) {
            throw new PortalException(HttpStatus.CONFLICT, "EMAIL_EXISTS",
                    "An account with this email already exists.");
        }

        sessions.create(userId, request, response);
        PortalUser user = new PortalUser(userId, "BANK", bank, name, email, "PENDING");
        return ResponseEntity.status(HttpStatus.CREATED).body(user.toMe());
    }

    @PostMapping("/login")
    Me login(@RequestBody LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        String email = normalizeEmail(body == null ? null : body.email());
        String password = body == null ? null : body.password();
        if (email.isEmpty() || password == null || password.isEmpty()) {
            throw new PortalException(HttpStatus.BAD_REQUEST, "INVALID_CREDENTIALS",
                    "Enter your email and password.");
        }

        limiter.checkAllowed(email, request);

        Optional<StoredUser> found = db.sql("""
                        SELECT id, role, bank, name, email, password_hash, status
                        FROM users WHERE lower(email) = ? LIMIT 1""")
                .param(email)
                .query((rs, i) -> new StoredUser(rs.getLong("id"), rs.getString("role"), rs.getString("bank"),
                        rs.getString("name"), rs.getString("email"), rs.getString("password_hash"),
                        rs.getString("status")))
                .optional();

        if (found.isEmpty() || !Passwords.verify(password, found.get().passwordHash())) {
            limiter.recordFailure(email, request);
            throw new PortalException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS",
                    "Invalid email or password.");
        }

        limiter.clearEmail(email);
        StoredUser stored = found.get();
        sessions.create(stored.id(), request, response);
        return stored.toUser().toMe();
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        sessions.destroy(request, response);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    Me me(HttpServletRequest request) {
        return auth.requireSignedIn(request).toMe();
    }

    private static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }
}
