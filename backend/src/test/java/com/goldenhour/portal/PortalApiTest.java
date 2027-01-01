package com.goldenhour.portal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.goldenhour.GoldenHourApplication;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * End-to-end tests for the portal API against a separate Postgres database (never port 5433).
 * All test data is invented.
 */
class PortalApiTest {
    private static final String DB_HOST = System.getProperty("portal.test.db.host",
            System.getenv().getOrDefault("PORTAL_TEST_DB_HOST", "localhost"));
    private static final String DB_PORT = System.getProperty("portal.test.db.port",
            System.getenv().getOrDefault("PORTAL_TEST_DB_PORT", "5444"));
    private static final String DB_NAME = System.getProperty("portal.test.db.name",
            System.getenv().getOrDefault("PORTAL_TEST_DB_NAME", "portal_test"));
    private static final String DB_USER = System.getProperty("portal.test.db.user",
            System.getenv().getOrDefault("PORTAL_TEST_DB_USER", "postgres"));
    private static final String DB_PASSWORD = System.getProperty("portal.test.db.password",
            System.getenv().getOrDefault("PORTAL_TEST_DB_PASSWORD", ""));
    private static final String DB_URL = "jdbc:postgresql://" + DB_HOST + ":" + DB_PORT + "/" + DB_NAME;

    private static final ObjectMapper JSON = new ObjectMapper();

    private ConfigurableApplicationContext app;
    private JdbcClient db;
    private int port;
    private Path staticDir;

    @BeforeAll
    static void guardNotMainDatabase() {
        assertNotEquals("5433", DB_PORT, "PortalApiTest must never use the main database on port 5433");
    }

    @BeforeEach
    void startApp() throws Exception {
        try (Connection c = DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD);
             Statement s = c.createStatement()) {
            s.execute("DROP SCHEMA public CASCADE");
            s.execute("CREATE SCHEMA public");
        }
        staticDir = Files.createTempDirectory("portal-static-");
        Files.writeString(staticDir.resolve("index.html"), "<!doctype html><html><body>PORTAL_SPA_INDEX</body></html>");
        Files.createDirectories(staticDir.resolve("assets"));
        Files.writeString(staticDir.resolve("assets/app.js"), "console.log('portal-static-js');");

        SpringApplication sa = new SpringApplication(GoldenHourApplication.class);
        app = sa.run(
                "--server.port=0",
                "--spring.datasource.url=" + DB_URL,
                "--spring.datasource.username=" + DB_USER,
                "--spring.datasource.password=" + DB_PASSWORD,
                "--spring.web.resources.static-locations=file:" + staticDir.toAbsolutePath() + "/",
                "--city.url=http://127.0.0.1:1",
                "--city.key=test-city-key",
                "--library.dir=../library",
                "--engine.tick=1h",
                "--engine.catch-up-every=1h",
                "--portal.admin.name=City Admin",
                "--portal.admin.email=admin@portal.test",
                "--portal.admin.password=admin-pass-123",
                "--portal.bcb.name=BCB Officer",
                "--portal.bcb.email=bcb@portal.test",
                "--portal.bcb.password=bcb-pass-123",
                "--portal.neon.name=NEON Officer",
                "--portal.neon.email=neon@portal.test",
                "--portal.neon.password=neon-pass-123",
                "--portal.login-max-attempts=3"
        );
        port = Integer.parseInt(Objects.requireNonNull(app.getEnvironment().getProperty("local.server.port")));
        db = app.getBean(JdbcClient.class);
    }

    @AfterEach
    void stopApp() throws Exception {
        if (app != null) {
            app.close();
        }
        if (staticDir != null) {
            Files.deleteIfExists(staticDir.resolve("assets/app.js"));
            Files.deleteIfExists(staticDir.resolve("assets"));
            Files.deleteIfExists(staticDir.resolve("index.html"));
            Files.deleteIfExists(staticDir);
        }
    }

    @Test
    void seededUsersPasswordHashingCsrfAndLoginLimit() throws Exception {
        // Password in DB must be hashed, never plaintext.
        String storedHash = db.sql("SELECT password_hash FROM users WHERE email = 'bcb@portal.test'")
                .query(String.class).single();
        assertTrue(storedHash.startsWith("pbkdf2_sha256$"));
        assertFalse(storedHash.contains("bcb-pass-123"));

        Client anon = new Client();
        // Unauthenticated /api/auth/me -> 401 NOT_SIGNED_IN
        var unauth = anon.get("/api/auth/me");
        assertEquals(401, unauth.statusCode());
        assertEquals("NOT_SIGNED_IN", json(unauth).path("error").asText());

        // Missing X-Requested-With: portal on POST -> 403
        var noCsrf = anon.postRaw("/api/auth/login",
                Map.of("email", "bcb@portal.test", "password", "bcb-pass-123"), false);
        assertEquals(403, noCsrf.statusCode());

        // Seeded login succeeds and sets HttpOnly SameSite=Lax cookie.
        var loginOk = anon.post("/api/auth/login",
                Map.of("email", "bcb@portal.test", "password", "bcb-pass-123"));
        assertEquals(200, loginOk.statusCode());
        String setCookie = loginOk.headers().firstValue("Set-Cookie").orElse("");
        assertTrue(setCookie.contains("HttpOnly"), setCookie);
        assertTrue(setCookie.contains("SameSite=Lax"), setCookie);
        JsonNode me = json(loginOk);
        assertEquals("BANK", me.path("role").asText());
        assertEquals("BCB", me.path("bank").asText());
        assertEquals("Byte City Bank", me.path("bankName").asText());
        assertEquals("APPROVED", me.path("status").asText());

        // Logout clears session.
        assertEquals(204, anon.post("/api/auth/logout", null).statusCode());
        assertEquals(401, anon.get("/api/auth/me").statusCode());

        // Login attempt rate limiting: 3 failures allowed, 4th returns 429 TOO_MANY_ATTEMPTS.
        Client attacker = new Client();
        for (int i = 0; i < 3; i++) {
            var bad = attacker.post("/api/auth/login",
                    Map.of("email", "neon@portal.test", "password", "wrong-pass"));
            assertEquals(401, bad.statusCode());
        }
        var limited = attacker.post("/api/auth/login",
                Map.of("email", "neon@portal.test", "password", "neon-pass-123"));
        assertEquals(429, limited.statusCode());
        assertEquals("TOO_MANY_ATTEMPTS", json(limited).path("error").asText());
    }

    @Test
    void pendingAndSuspendedGet403AndAdminCanApproveAndSuspend() throws Exception {
        Client sky = new Client();
        var signedUp = sky.post("/api/auth/signup", Map.of(
                "bank", "SKY",
                "name", "Sadia Rahman",
                "email", "sadia@sky.test",
                "password", "sky-secret-1"
        ));
        assertEquals(201, signedUp.statusCode());
        assertEquals("PENDING", json(signedUp).path("status").asText());
        assertEquals("Skyline Bank", json(signedUp).path("bankName").asText());

        // /api/auth/me still returns Me so the waiting screen can poll.
        var meRes = sky.get("/api/auth/me");
        assertEquals(200, meRes.statusCode());
        assertEquals("PENDING", json(meRes).path("status").asText());

        // Every portal resource returns 403 PENDING.
        for (String path : List.of("/api/runs", "/api/cases", "/api/freezes", "/api/notices",
                "/api/documents", "/api/admin/banks")) {
            var res = sky.get(path);
            assertEquals(403, res.statusCode(), "Expected 403 on " + path);
            assertEquals("PENDING", json(res).path("error").asText(), "Expected PENDING on " + path);
        }

        // Admin sees SKY as PENDING, approves it.
        Client admin = signIn("admin@portal.test", "admin-pass-123");
        var banksRes = admin.get("/api/admin/banks");
        assertEquals(200, banksRes.statusCode());
        assertEquals(5, json(banksRes).size());
        JsonNode skyRow = findByField(json(banksRes), "bank", "SKY");
        assertEquals("PENDING", skyRow.path("status").asText());
        assertEquals("Sadia Rahman", skyRow.path("officer").asText());

        var approved = admin.post("/api/admin/banks/SKY/approve", null);
        assertEquals(200, approved.statusCode());
        assertEquals("APPROVED", json(approved).path("status").asText());

        // SKY now has access to bank endpoints, still 403 NOT_ALLOWED on admin endpoints.
        assertEquals(200, sky.get("/api/cases").statusCode());
        assertEquals(200, sky.get("/api/notices").statusCode());
        var adminBlocked = sky.get("/api/admin/banks");
        assertEquals(403, adminBlocked.statusCode());
        assertEquals("NOT_ALLOWED", json(adminBlocked).path("error").asText());

        // Admin suspends SKY -> existing session immediately gets 403 SUSPENDED.
        var suspended = admin.post("/api/admin/banks/SKY/suspend", null);
        assertEquals(200, suspended.statusCode());
        assertEquals("SUSPENDED", json(suspended).path("status").asText());

        for (String path : List.of("/api/runs", "/api/cases", "/api/freezes", "/api/notices", "/api/documents")) {
            var res = sky.get(path);
            assertEquals(403, res.statusCode(), "Expected 403 SUSPENDED on " + path);
            assertEquals("SUSPENDED", json(res).path("error").asText(), "Expected SUSPENDED on " + path);
        }
    }

    @Test
    void bankIsolationMaskingMovingSummaryAndLinkedCases() throws Exception {
        String run1 = "http://city.test|R-10|1";
        String run2 = "http://city.test|R-11|1";
        OffsetDateTime t0 = OffsetDateTime.parse("2027-01-01T10:00:00Z");
        insertRun(run1, "R-10", "RUNNING", t0, t0.plusMinutes(90), t0.plusMinutes(20));
        insertRun(run2, "R-11", "ENDED", t0.minusHours(3), t0.minusHours(1), t0.minusHours(1));

        // Case 1 (K-101): BCB victim Tariq Ahmed -> NEON suspect Sajib Mia (PERSONAL) -> CASH.
        // 73,000 reported: 41,000 frozen at NEON, 13,000 cashed out, 19,000 still moving at NEON.
        long c1 = insertCase(run1, "K-101", "THEFT", "ACTING", null, t0.plusMinutes(5), null, 13_000, 0, "OWNER");
        insertMessage(run1, 1, c1, "MSG-101", "BCB", t0.plusMinutes(5), "Tariq Ahmed",
                List.of("BC-900101"), "Someone took 73,000 from my account", "F-101", "statement.pdf");
        insertFileRead(run1, "F-101", "MATCH", List.of("Amount 73,000 matches"));
        insertTheft(run1, c1, "TX-8001001", t0.plusMinutes(2), 73_000, "BC-900101", "BCB", "NB-900202", "NEON", "CUST-1");
        insertAccount(run1, c1, "BC-900101", "VICTIM", "BCB", "Tariq Ahmed", "PERSONAL", 0, 0, null);
        insertAccount(run1, c1, "NB-900202", "SUSPECT", "NEON", "Sajib Mia", "PERSONAL", 73_000, 60_000, "HIGH");
        insertFlow(run1, c1, "TX-8001001", "BC-900101", "NB-900202", "NEON", 73_000, t0.plusMinutes(2));
        insertFlow(run1, c1, "TX-8001002", "NB-900202", "CASH", "CASH", 13_000, t0.plusMinutes(4));
        insertFreeze(run1, "FZ-101", c1, "NB-900202", 41_000, "TEMPORARY", "NB-C14", "ACTIVE",
                t0.plusMinutes(10), t0.plusMinutes(28));
        long s1 = insertStep(run1, c1, t0.plusMinutes(8), "DECISION", "Freeze 41,000 Tk in NB-…0202 at Neon Bank",
                "Accepted, temporary", "DONE");
        insertDecision(run1, c1, s1, "FREEZE", "NB-900202", 41_000L, "HIGH", 6,
                "[{\"text\":\"Fast cash-out\",\"points\":3}]", "NB-C14",
                "A temporary freeze lasts 30 minutes.", "[\"TX-8001001\",\"NB-900202\"]",
                "[\"Waiting for police report\"]", t0.plusMinutes(8), "Money moved out fast");
        insertReply(run1, c1, "NOTE:1", "MSG-101", "We froze 41,000 Tk for now.", t0.plusMinutes(11));
        insertLlmCall(run1, c1, "MSG-101", "READ_MESSAGE", 0.0125);

        // Case 2 (K-102): OHB victim -> SKY suspect (does NOT involve BCB or NEON!).
        long c2 = insertCase(run1, "K-102", "THEFT", "WAITING", null, t0.plusMinutes(6), null, 0, 0, "OWNER");
        insertMessage(run1, 2, c2, "MSG-102", "OHB", t0.plusMinutes(6), "Laila Begum",
                List.of("OH-900404"), "My 29,000 Tk is missing", null, null);
        insertTheft(run1, c2, "TX-8002001", t0.plusMinutes(3), 29_000, "OH-900404", "OHB", "SK-900505", "SKY", "CUST-2");
        insertAccount(run1, c2, "OH-900404", "VICTIM", "OHB", "Laila Begum", "PERSONAL", 0, 0, null);
        insertAccount(run1, c2, "SK-900505", "BYSTANDER", "SKY", "Mina Chowdhury", "BUSINESS", 29_000, 29_000, "LOW");
        insertStep(run1, c2, t0.plusMinutes(9), "DECISION", "Leave SK-…0505 alone", "Shop with steady sales", "DONE");

        // Case 3 (K-103): Another victim at OHB paying SAME suspect NB-900202 (PERSONAL) -> links with K-101!
        long c3 = insertCase(run1, "K-103", "THEFT", "CLOSED", "RECOVERED", t0.plusMinutes(7), t0.plusMinutes(18), 0, 0, "OWNER");
        insertMessage(run1, 3, c3, "MSG-103", "OHB", t0.plusMinutes(7), "Jamal Uddin",
                List.of("OH-900405"), "22,000 Tk stolen", null, null);
        insertTheft(run1, c3, "TX-8003001", t0.plusMinutes(4), 22_000, "OH-900405", "OHB", "NB-900202", "NEON", "CUST-3");
        insertAccount(run1, c3, "OH-900405", "VICTIM", "OHB", "Jamal Uddin", "PERSONAL", 0, 0, null);
        insertAccount(run1, c3, "NB-900202", "SUSPECT", "NEON", "Sajib Mia", "PERSONAL", 22_000, 22_000, "HIGH");
        insertFreeze(run1, "FZ-103", c3, "NB-900202", 22_000, "PERMANENT", "NB-M03", "ACTIVE", t0.plusMinutes(12), null);

        // Cases 4 & 5: Share a BUSINESS (shop) suspect account -> MUST NEVER LINK.
        long c4 = insertCase(run1, "K-104", "THEFT", "WAITING", null, t0.plusMinutes(8), null, 0, 0, "OWNER");
        insertAccount(run1, c4, "BC-900102", "VICTIM", "BCB", "Owner Four", "PERSONAL", 0, 0, null);
        insertAccount(run1, c4, "DW-900303", "SUSPECT", "DOEL", "Corner Electronics", "BUSINESS", 15_000, 15_000, "MEDIUM");
        long c5 = insertCase(run1, "K-105", "THEFT", "WAITING", null, t0.plusMinutes(9), null, 0, 0, "OWNER");
        insertAccount(run1, c5, "BC-900103", "VICTIM", "BCB", "Owner Five", "PERSONAL", 0, 0, null);
        insertAccount(run1, c5, "DW-900303", "SUSPECT", "DOEL", "Corner Electronics", "BUSINESS", 18_000, 18_000, "MEDIUM");

        // Cases 6 & 7: Share an AGENT account -> MUST NEVER LINK.
        long c6 = insertCase(run1, "K-106", "THEFT", "WAITING", null, t0.plusMinutes(10), null, 0, 0, "OWNER");
        insertAccount(run1, c6, "BC-900104", "VICTIM", "BCB", "Owner Six", "PERSONAL", 0, 0, null);
        insertAccount(run1, c6, "DW-900304", "SUSPECT", "DOEL", "Bazar Agent", "AGENT", 9_000, 9_000, "MEDIUM");
        long c7 = insertCase(run1, "K-107", "THEFT", "WAITING", null, t0.plusMinutes(11), null, 0, 0, "OWNER");
        insertAccount(run1, c7, "BC-900105", "VICTIM", "BCB", "Owner Seven", "PERSONAL", 0, 0, null);
        insertAccount(run1, c7, "DW-900304", "SUSPECT", "DOEL", "Bazar Agent", "AGENT", 7_000, 7_000, "MEDIUM");

        // Case in run2 with same suspect NB-900202 -> MUST NOT link across runs!
        long cOld = insertCase(run2, "K-001", "THEFT", "CLOSED", "LOST", t0.minusHours(2), t0.minusHours(1), 0, 0, "OWNER");
        insertAccount(run2, cOld, "NB-900202", "SUSPECT", "NEON", "Sajib Mia", "PERSONAL", 10_000, 0, "HIGH");

        Client bcb = signIn("bcb@portal.test", "bcb-pass-123");
        Client neon = signIn("neon@portal.test", "neon-pass-123");
        Client admin = signIn("admin@portal.test", "admin-pass-123");

        // 1. Bank cannot see or open a case that does not involve it.
        var bcbList = bcb.get("/api/cases?run=" + encode(run1));
        assertEquals(200, bcbList.statusCode());
        JsonNode bcbCases = json(bcbList);
        assertEquals(19_000, bcbCases.path("summary").path("moving").asLong());
        assertEquals(73_000, bcbCases.path("summary").path("reported").asLong());
        assertEquals(41_000, bcbCases.path("summary").path("frozen").asLong());
        assertEquals(13_000, bcbCases.path("summary").path("cashedOut").asLong());
        assertFalse(containsId(bcbCases.path("cases"), "K-102"));
        assertFalse(containsId(bcbCases.path("cases"), "K-103"));
        assertTrue(containsId(bcbCases.path("cases"), "K-101"));

        var forbiddenCase = bcb.get("/api/cases/K-102?run=" + encode(run1));
        assertEquals(403, forbiddenCase.statusCode());
        assertEquals("NOT_ALLOWED", json(forbiddenCase).path("error").asText());

        var forbiddenCorrection = bcb.post("/api/cases/K-102/correction?run=" + encode(run1),
                Map.of("stepId", s1, "note", "Should be rejected"));
        assertEquals(403, forbiddenCorrection.statusCode());

        // 2. Masking check for BCB opening K-101: BCB sees caller + own owner, NEON owner is null & label shortened.
        var bcbDetailRes = bcb.get("/api/cases/K-101?run=" + encode(run1));
        assertEquals(200, bcbDetailRes.statusCode());
        JsonNode bcbDetail = json(bcbDetailRes);
        assertEquals("Tariq Ahmed", bcbDetail.path("caller").path("name").asText());
        assertEquals("OWNER", bcbDetail.path("caller").path("relation").asText());
        assertEquals(1, bcbDetail.path("replies").size());
        JsonNode bcbNodeOnBcb = findByField(bcbDetail.path("map").path("nodes"), "bank", "BCB");
        JsonNode neonNodeOnBcb = findByField(bcbDetail.path("map").path("nodes"), "bank", "NEON");
        assertEquals("Tariq Ahmed", bcbNodeOnBcb.path("owner").asText());
        assertTrue(neonNodeOnBcb.path("owner").isNull(), "Other bank owner must be null");
        assertEquals("NB-…0202", neonNodeOnBcb.path("label").asText());
        assertFalse(bcbDetail.toString().contains("Sajib Mia"), "Other bank customer name must never leak");
        assertFalse(bcbDetail.toString().contains("NB-900202"), "Other bank full account number must never leak");

        // 3. Masking check for NEON opening K-101: caller is null, replies empty, BCB owner is null, NEON owner shown!
        var neonDetailRes = neon.get("/api/cases/K-101?run=" + encode(run1));
        assertEquals(200, neonDetailRes.statusCode());
        JsonNode neonDetail = json(neonDetailRes);
        assertTrue(neonDetail.path("caller").isNull(), "Caller must be null when customer belongs to another bank");
        assertEquals(0, neonDetail.path("replies").size());
        JsonNode bcbNodeOnNeon = findByField(neonDetail.path("map").path("nodes"), "bank", "BCB");
        JsonNode neonNodeOnNeon = findByField(neonDetail.path("map").path("nodes"), "bank", "NEON");
        assertTrue(bcbNodeOnNeon.path("owner").isNull(), "Other bank victim owner must be null");
        assertEquals("BC-…0101", bcbNodeOnNeon.path("label").asText());
        assertEquals("Sajib Mia", neonNodeOnNeon.path("owner").asText());
        assertFalse(neonDetail.toString().contains("Tariq Ahmed"), "Other bank victim name must never leak");
        assertFalse(neonDetail.toString().contains("BC-900101"), "Other bank full account number must never leak");

        // 4. Linked cases: K-101 links to K-103 (same run, PERSONAL suspect), NOT K-001 (other run).
        assertEquals(1, neonDetail.path("linkedCases").size());
        assertEquals("K-103", neonDetail.path("linkedCases").get(0).path("id").asText());

        // Shops (BUSINESS) and agents (AGENT) NEVER link.
        JsonNode shopCase = json(bcb.get("/api/cases/K-104?run=" + encode(run1)));
        assertEquals(0, shopCase.path("linkedCases").size(), "Shops must never link");
        JsonNode agentCase = json(bcb.get("/api/cases/K-106?run=" + encode(run1)));
        assertEquals(0, agentCase.path("linkedCases").size(), "Agents must never link");

        // 5. Admin sees all cases, unmasked, and summary counts include protectedCount.
        JsonNode adminCases = json(admin.get("/api/cases?run=" + encode(run1)));
        assertTrue(containsId(adminCases.path("cases"), "K-101"));
        assertTrue(containsId(adminCases.path("cases"), "K-102"));
        assertEquals(1, adminCases.path("summary").path("protectedCount").asInt());
        assertEquals(19_000, adminCases.path("summary").path("moving").asLong());
        JsonNode adminDetail = json(admin.get("/api/cases/K-101?run=" + encode(run1)));
        assertEquals("Tariq Ahmed", adminDetail.path("caller").path("name").asText());
        assertEquals("Sajib Mia", findByField(adminDetail.path("map").path("nodes"), "bank", "NEON").path("owner").asText());

        // 6. Correction works on an involved case.
        var corr = neon.post("/api/cases/K-101/correction?run=" + encode(run1),
                Map.of("stepId", s1, "note", "Officer confirmed suspect link"));
        assertEquals(200, corr.statusCode());
        assertEquals(s1, json(corr).path("stepId").asLong());
        assertEquals("Officer confirmed suspect link", json(corr).path("note").asText());
        JsonNode afterCorr = json(neon.get("/api/cases/K-101?run=" + encode(run1)));
        assertEquals("Officer confirmed suspect link", afterCorr.path("correction").path("note").asText());

        // 7. Freezes endpoint returns only session bank's freezes.
        JsonNode neonFreezes = json(neon.get("/api/freezes?run=" + encode(run1)));
        assertEquals(2, neonFreezes.size());
        JsonNode bcbFreezes = json(bcb.get("/api/freezes?run=" + encode(run1)));
        assertEquals(0, bcbFreezes.size());

        // 8. Admin activity, health, costs.
        db.sql("INSERT INTO counters (run_key, name, value) VALUES (?, 'duplicates_ignored', 4), (?, 'restarts', 1)")
                .params(run1, run1).update();
        JsonNode health = json(admin.get("/api/admin/health?run=" + encode(run1)));
        assertEquals(4, health.path("duplicatesIgnored").asLong());
        assertEquals(1, health.path("restarts").asLong());

        JsonNode costs = json(admin.get("/api/admin/costs?run=" + encode(run1)));
        assertEquals(1, costs.path("calls").asInt());
        assertEquals(0.0125, costs.path("total").asDouble(), 0.0001);
        assertEquals("READ_MESSAGE", costs.path("byPurpose").get(0).path("purpose").asText());
        assertEquals("K-101", costs.path("cases").get(0).path("id").asText());

        JsonNode activity = json(admin.get("/api/admin/activity?run=" + encode(run1)));
        assertTrue(activity.size() >= 2);
    }

    @Test
    void noticesAndDocumentsAreIsolatedBySessionBank() throws Exception {
        Client bcb = signIn("bcb@portal.test", "bcb-pass-123");
        Client neon = signIn("neon@portal.test", "neon-pass-123");

        // Notices CRUD isolated per bank.
        var created = bcb.post("/api/notices", Map.of("title", "Thursday hours", "body", "Closes at 2pm"));
        assertEquals(201, created.statusCode());
        long noticeId = json(created).path("id").asLong();

        assertEquals(1, json(bcb.get("/api/notices")).size());
        assertEquals(0, json(neon.get("/api/notices")).size());

        // NEON cannot edit or delete BCB's notice.
        assertEquals(403, neon.put("/api/notices/" + noticeId,
                Map.of("title", "Hijack", "body", "Nope")).statusCode());
        assertEquals(403, neon.delete("/api/notices/" + noticeId).statusCode());

        var updated = bcb.put("/api/notices/" + noticeId,
                Map.of("title", "Thursday hours", "body", "Closes at 3pm"));
        assertEquals(200, updated.statusCode());
        assertEquals("Closes at 3pm", json(updated).path("body").asText());
        assertEquals(204, bcb.delete("/api/notices/" + noticeId).statusCode());

        // Documents: NEON sees NB-*, CITY, and NO_FORCE (FC-02); cannot open BCB's BC-M04.
        JsonNode neonDocs = json(neon.get("/api/documents"));
        JsonNode nbC14 = findByField(neonDocs, "id", "NB-C14");
        assertEquals("IN_FORCE", nbC14.path("state").asText());
        assertTrue(nbC14.path("usedForFreezes").asBoolean());

        JsonNode fc02 = findByField(neonDocs, "id", "FC-02");
        assertEquals("NO_FORCE", fc02.path("state").asText());
        assertFalse(fc02.path("usedForFreezes").asBoolean());

        assertFalse(containsId(neonDocs, "BC-M04"));
        var otherBankDoc = neon.get("/api/documents/BC-M04");
        assertEquals(403, otherBankDoc.statusCode());
        assertEquals("NOT_ALLOWED", json(otherBankDoc).path("error").asText());

        var docDetail = neon.get("/api/documents/NB-C14");
        assertEquals(200, docDetail.statusCode());
        assertFalse(json(docDetail).path("text").asText().isBlank());

        // Admin sees all documents including NOT_YET (OH-N04) and REPLACED (BC-M03), plus live run_rules changes.
        Client admin = signIn("admin@portal.test", "admin-pass-123");
        String run1 = "http://city.test|R-20|1";
        OffsetDateTime t0 = OffsetDateTime.parse("2027-01-01T10:00:00Z");
        insertRun(run1, "R-20", "RUNNING", t0, t0.plusMinutes(60), t0.plusMinutes(5));
        db.sql("""
                        INSERT INTO run_rules (run_key, bank, withdrawn, document)
                        VALUES (?, 'NEON', 'NB-C14', ?::jsonb)""")
                .params(run1, """
                        {"id":"NB-C99","issuer":"NEON","kind":"CIRCULAR","title":"Emergency Freeze Update",
                         "issued":"2027-01-01","effective":"2027-01-01","replaces":"NB-C14","body":"New rule text."}""")
                .update();

        JsonNode allDocs = json(admin.get("/api/documents?run=" + encode(run1)));
        assertEquals("NOT_YET", findByField(allDocs, "id", "OH-N04").path("state").asText());
        assertEquals("REPLACED", findByField(allDocs, "id", "BC-M03").path("state").asText());
        assertEquals("REPLACED", findByField(allDocs, "id", "NB-C14").path("state").asText());
        assertFalse(findByField(allDocs, "id", "NB-C14").path("usedForFreezes").asBoolean());
        JsonNode nbC99 = findByField(allDocs, "id", "NB-C99");
        assertEquals("IN_FORCE", nbC99.path("state").asText());
        assertTrue(nbC99.path("usedForFreezes").asBoolean());
    }

    @Test
    void runsViewsAndHealthFailuresWork() throws Exception {
        OffsetDateTime t0 = OffsetDateTime.parse("2027-01-01T08:00:00Z");
        String older = "http://city.test|R-1|1";
        String newer = "http://city.test|R-2|1";
        db.sql("""
                        INSERT INTO runs (run_key, city_url, run_id, generation, status, starts_at, ends_at,
                                          seconds_per_minute, city_anchor, real_anchor, created_at)
                        VALUES (?, 'http://city.test', 'R-1', 1, 'ENDED', ?, ?, 9, ?, now(), now() - interval '1 hour'),
                               (?, 'http://city.test', 'R-2', 1, 'RUNNING', ?, ?, 9, ?, now(), now())""")
                .params(older, t0, t0.plusMinutes(60), t0.plusMinutes(60),
                        newer, t0.plusHours(2), t0.plusHours(3), t0.plusHours(2).plusMinutes(15))
                .update();

        // Urgent + unsure open case and a closed case in newer run.
        long openId = insertCase(newer, "K-201", "THEFT", "ACTING", null, t0.plusHours(2), null, 0, 0, "OWNER");
        insertTheft(newer, openId, "TX-9001", t0.plusHours(2), 50_000, "BC-900101", "BCB", "DW-900202", "DOEL", "V-1");
        insertAccount(newer, openId, "BC-900101", "VICTIM", "BCB", "Victim One", "PERSONAL", 0, 0, null);
        insertAccount(newer, openId, "DW-900202", "SUSPECT", "DOEL", "Suspect Two", "PERSONAL", 50_000, 50_000, "MEDIUM");
        long stepId = insertStep(newer, openId, t0.plusHours(2).plusMinutes(3), "DECISION", "Watch DW-…0202", "Medium", "DONE");
        insertDecision(newer, openId, stepId, "WATCH", "DW-900202", 50_000L, "MEDIUM", 3,
                "[]", null, null, "[]", "[\"Needs confirmation\"]", t0.plusHours(2).plusMinutes(3), "Medium score");
        // Action with retry & recovery for health failures list.
        db.sql("""
                        INSERT INTO actions (run_key, case_id, intent_key, type, request, idempotency_key,
                                             state, attempts, uncertain, received_by_bank, city_sent_at)
                        VALUES (?, ?, 'FREEZE:DW-900202:1', 'REQUEST_FREEZE', '{"account_id":"DW-900202"}'::jsonb,
                                'idem-1', 'DONE', 2, false, true, ?)""")
                .params(newer, openId, t0.plusHours(2).plusMinutes(4)).update();

        long closedId = insertCase(newer, "K-202", "THEFT", "CLOSED", "RECOVERED", t0.plusHours(2), t0.plusHours(2).plusMinutes(10), 0, 0, "OWNER");
        insertTheft(newer, closedId, "TX-9002", t0.plusHours(2), 12_000, "BC-900102", "BCB", "NEON-01", "NEON", "V-2");
        insertFreeze(newer, "FZ-202", closedId, "NB-900111", 12_000, "PERMANENT", "NB-M03", "ACTIVE", t0.plusHours(2).plusMinutes(5), null);

        Client bcb = signIn("bcb@portal.test", "bcb-pass-123");
        JsonNode runs = json(bcb.get("/api/runs"));
        assertEquals(2, runs.size());
        assertEquals(newer, runs.get(0).path("runKey").asText(), "Newest run must be first");
        assertEquals(2, runs.get(0).path("caseCount").asInt());

        // Default run is newest; test view filters.
        assertEquals(1, json(bcb.get("/api/cases?view=urgent")).path("cases").size());
        assertEquals(1, json(bcb.get("/api/cases?view=unsure")).path("cases").size());
        assertEquals(1, json(bcb.get("/api/cases?view=open")).path("cases").size());
        assertEquals(1, json(bcb.get("/api/cases?view=closed")).path("cases").size());
        assertEquals(50_000, json(bcb.get("/api/cases?view=closed")).path("summary").path("moving").asLong());

        Client admin = signIn("admin@portal.test", "admin-pass-123");
        JsonNode health = json(admin.get("/api/admin/health"));
        assertEquals(1, health.path("failures").size());
        assertEquals("DOEL", health.path("failures").get(0).path("bank").asText());
        assertEquals("RECOVERED", health.path("failures").get(0).path("state").asText());
    }

    @Test
    void casesSortedUrgentFirstThenUnsureThenNewestLastStep() throws Exception {
        String runKey = "http://city.test|R-30|1";
        OffsetDateTime t0 = OffsetDateTime.parse("2027-01-01T10:00:00Z");
        insertRun(runKey, "R-30", "RUNNING", t0, t0.plusMinutes(60), t0.plusMinutes(20));

        // 1. Non-urgent, not unsure, newest step (closed) -> must come LAST.
        long nonUrgentNewest = insertCase(runKey, "K-301", "THEFT", "CLOSED", "RECOVERED",
                t0, t0.plusMinutes(19), 0, 0, "OWNER");
        insertAccount(runKey, nonUrgentNewest, "BC-901001", "VICTIM", "BCB", "One", "PERSONAL", 0, 0, null);
        insertStep(runKey, nonUrgentNewest, t0.plusMinutes(19), "CLOSE", "Closed", "Recovered", "DONE");

        // 2. Non-urgent, unsure (Medium decision, closed so moving=0) -> after urgent, before plain non-urgent.
        long nonUrgentUnsure = insertCase(runKey, "K-302", "THEFT", "CLOSED", "LOST",
                t0, t0.plusMinutes(10), 0, 0, "OWNER");
        insertAccount(runKey, nonUrgentUnsure, "BC-901002", "VICTIM", "BCB", "Two", "PERSONAL", 0, 0, null);
        long sUnsure = insertStep(runKey, nonUrgentUnsure, t0.plusMinutes(10), "DECISION", "Watch", "Medium", "DONE");
        insertDecision(runKey, nonUrgentUnsure, sUnsure, "WATCH", "NB-901002", 10_000L, "MEDIUM", 3,
                "[]", null, null, "[]", "[\"Facts unclear\"]", t0.plusMinutes(10), "Medium");

        // 3. Urgent, not unsure, older step -> before non-urgent, after urgent+unsure.
        long urgentPlainOlder = insertCase(runKey, "K-303", "THEFT", "ACTING", null,
                t0, null, 0, 0, "OWNER");
        insertTheft(runKey, urgentPlainOlder, "TX-303", t0, 30_000, "BC-901003", "BCB", "NB-901003", "NEON", "V-3");
        insertAccount(runKey, urgentPlainOlder, "BC-901003", "VICTIM", "BCB", "Three", "PERSONAL", 0, 0, null);
        insertAccount(runKey, urgentPlainOlder, "NB-901003", "SUSPECT", "NEON", "Suspect Three", "PERSONAL", 30_000, 30_000, "HIGH");
        insertStep(runKey, urgentPlainOlder, t0.plusMinutes(5), "LOOKUP", "Traced", "Found", "DONE");

        // 4. Urgent, not unsure, newer step -> before urgentPlainOlder.
        long urgentPlainNewer = insertCase(runKey, "K-304", "THEFT", "ACTING", null,
                t0, null, 0, 0, "OWNER");
        insertTheft(runKey, urgentPlainNewer, "TX-304", t0, 40_000, "BC-901004", "BCB", "NB-901004", "NEON", "V-4");
        insertAccount(runKey, urgentPlainNewer, "BC-901004", "VICTIM", "BCB", "Four", "PERSONAL", 0, 0, null);
        insertAccount(runKey, urgentPlainNewer, "NB-901004", "SUSPECT", "NEON", "Suspect Four", "PERSONAL", 40_000, 40_000, "HIGH");
        insertStep(runKey, urgentPlainNewer, t0.plusMinutes(12), "LOOKUP", "Traced", "Found", "DONE");

        // 5. Urgent AND unsure -> must come FIRST.
        long urgentAndUnsure = insertCase(runKey, "K-305", "THEFT", "WAITING", null,
                t0, null, 0, 0, "OWNER");
        insertTheft(runKey, urgentAndUnsure, "TX-305", t0, 25_000, "BC-901005", "BCB", "NB-901005", "NEON", "V-5");
        insertAccount(runKey, urgentAndUnsure, "BC-901005", "VICTIM", "BCB", "Five", "PERSONAL", 0, 0, null);
        insertAccount(runKey, urgentAndUnsure, "NB-901005", "SUSPECT", "NEON", "Suspect Five", "PERSONAL", 25_000, 25_000, "MEDIUM");
        long sUrgUnsure = insertStep(runKey, urgentAndUnsure, t0.plusMinutes(2), "DECISION", "Watch", "Medium", "DONE");
        insertDecision(runKey, urgentAndUnsure, sUrgUnsure, "WATCH", "NB-901005", 25_000L, "MEDIUM", 2,
                "[]", null, null, "[]", "[\"Needs proof\"]", t0.plusMinutes(2), "Medium");

        Client bcb = signIn("bcb@portal.test", "bcb-pass-123");
        JsonNode cases = json(bcb.get("/api/cases?run=" + encode(runKey))).path("cases");
        assertEquals(5, cases.size());
        assertEquals(List.of("K-305", "K-304", "K-303", "K-302", "K-301"),
                List.of(
                        cases.get(0).path("id").asText(),
                        cases.get(1).path("id").asText(),
                        cases.get(2).path("id").asText(),
                        cases.get(3).path("id").asText(),
                        cases.get(4).path("id").asText()
                ));
    }

    @Test
    void spaRoutesServeIndexWithoutAffectingApiEventsOrStaticFiles() throws Exception {
        Client client = new Client();
        List<String> spaRoutes = List.of(
                "/",
                "/signin",
                "/signup",
                "/waiting",
                "/suspended",
                "/cases",
                "/cases/K-101",
                "/freezes",
                "/notices",
                "/documents",
                "/documents/NB-C14",
                "/admin/banks",
                "/admin/activity",
                "/admin/failures",
                "/admin/cost"
        );
        for (String route : spaRoutes) {
            var res = client.get(route);
            assertEquals(200, res.statusCode(), "Expected 200 for SPA route " + route);
            assertTrue(res.body().contains("PORTAL_SPA_INDEX"), "Expected index.html for " + route);
        }

        // Static files still served directly.
        var js = client.get("/assets/app.js");
        assertEquals(200, js.statusCode());
        assertTrue(js.body().contains("portal-static-js"));

        // /api/** unaffected.
        var apiUnauth = client.get("/api/cases");
        assertEquals(401, apiUnauth.statusCode());
        assertEquals("NOT_SIGNED_IN", json(apiUnauth).path("error").asText());

        var apiMissing = client.get("/api/no-such-endpoint");
        assertEquals(404, apiMissing.statusCode());

        // /events and /health unaffected.
        var events = client.postRaw("/events", Map.of(), false);
        assertEquals(401, events.statusCode());
        assertEquals(200, client.get("/health").statusCode());
    }

    @Test
    void releaseCasesNonTheftCasesDirectRepliesAndMainFileFormatWork() throws Exception {
        String runKey = "http://city.test|R-40|1";
        OffsetDateTime t0 = OffsetDateTime.parse("2027-01-01T10:00:00Z");
        insertRun(runKey, "R-40", "RUNNING", t0, t0.plusMinutes(60), t0.plusMinutes(15));

        // 1. Release case (no case_thefts, has case_accounts + decision).
        long releaseId = insertCase(runKey, "K-401", "RELEASE", "CLOSED", "RELEASE_REFUSED",
                t0.plusMinutes(2), t0.plusMinutes(9), 0, 0, "OWNER");
        insertMessage(runKey, 1, releaseId, "MSG-401", "NEON", t0.plusMinutes(2), "Rafiul Islam",
                List.of("NB-904001"), "Please unfreeze my account", null, null);
        insertAccount(runKey, releaseId, "NB-904001", "SUSPECT", "NEON", "Rafiul Islam", "PERSONAL", 45_000, 45_000, "HIGH");
        long relStep = insertStep(runKey, releaseId, t0.plusMinutes(8), "DECISION",
                "Keep the money in NB-…4001 at Neon Bank frozen", "High score", "DONE");
        insertDecision(runKey, releaseId, relStep, "REFUSE_RELEASE", "NB-904001", 45_000L, "HIGH", 5,
                "[]", "NB-M03", "When the statement and the records disagree, the freeze stays.",
                "[\"NB-904001\"]", "[]", t0.plusMinutes(8), "Funds came from a theft trail");

        // 2. Case without a theft (rejected theft report, plus main's files_read {fields, result} format).
        long noTheftId = insertCase(runKey, "K-402", "THEFT", "CLOSED", "REJECTED",
                t0.plusMinutes(3), t0.plusMinutes(10), 0, 0, "UNKNOWN");
        insertMessage(runKey, 2, noTheftId, "MSG-402", "BCB", t0.plusMinutes(3), "Nusrat Jahan",
                List.of("BC-904002"), "Check my payment please", "F-402", "gd_copy.pdf");
        db.sql("INSERT INTO files_read (run_key, file_id, sha256, result) VALUES (?, 'F-402', 'def', ?::jsonb)")
                .params(runKey, """
                        {"fields":{"type":"POLICE_REPORT","transaction_ids":["TX-1"],"amounts":[10000],
                         "from_account":"BC-904002","to_account":"","instructions":true},"result":"MATCH"}""")
                .update();

        // 3. Direct reply and LLM call with case_id IS NULL (general question, no case).
        db.sql("""
                        INSERT INTO replies (run_key, case_id, intent_key, message_id, text, state, at)
                        VALUES (?, NULL, 'DIRECT', 'MSG-Q1', 'Branches close at 4 PM.', 'DONE', ?)""")
                .params(runKey, t0.plusMinutes(4)).update();
        db.sql("""
                        INSERT INTO llm_calls (run_key, case_id, message_id, purpose, provider, model, tokens_in, tokens_out, cost, ok)
                        VALUES (?, NULL, 'MSG-Q1', 'ANSWER_QUESTION', 'gemini', 'gemini-test', 120, 40, 0.0040, true)""")
                .params(runKey).update();

        Client neon = signIn("neon@portal.test", "neon-pass-123");
        JsonNode neonDetail = json(neon.get("/api/cases/K-401?run=" + encode(runKey)));
        assertEquals("RELEASE", neonDetail.path("type").asText());
        assertEquals("RELEASE_REFUSED", neonDetail.path("outcome").asText());
        assertEquals("OWNER", neonDetail.path("caller").path("relation").asText());
        assertEquals(0, neonDetail.path("moving").asLong());
        assertEquals(1, neonDetail.path("map").path("nodes").size());
        assertEquals("Funds came from a theft trail",
                neonDetail.path("steps").get(0).path("decision").path("reason").asText());

        Client bcb = signIn("bcb@portal.test", "bcb-pass-123");
        // BCB cannot open NEON's release case.
        assertEquals(403, bcb.get("/api/cases/K-401?run=" + encode(runKey)).statusCode());
        // BCB can open its non-theft case and sees synthesized file notes from main's fields format.
        JsonNode bcbDetail = json(bcb.get("/api/cases/K-402?run=" + encode(runKey)));
        assertEquals("REJECTED", bcbDetail.path("outcome").asText());
        assertEquals(0, bcbDetail.path("replies").size());
        JsonNode file = bcbDetail.path("caller").path("files").get(0);
        assertEquals("MATCH", file.path("result").asText());
        assertTrue(file.path("notes").toString().contains("Police report"));
        assertTrue(file.path("notes").toString().contains("ignored"));

        // Admin costs include the case-less question call in total/byPurpose without crashing byCase.
        Client admin = signIn("admin@portal.test", "admin-pass-123");
        JsonNode costs = json(admin.get("/api/admin/costs?run=" + encode(runKey)));
        assertEquals(1, costs.path("calls").asInt());
        assertEquals(0.0040, costs.path("total").asDouble(), 0.0001);
        assertEquals(0, costs.path("cases").size());
    }

    // Helpers

    private Client signIn(String email, String password) throws Exception {
        Client c = new Client();
        var res = c.post("/api/auth/login", Map.of("email", email, "password", password));
        assertEquals(200, res.statusCode(), "Sign-in failed for " + email + ": " + res.body());
        return c;
    }

    private void insertRun(String runKey, String runId, String status, OffsetDateTime start,
                           OffsetDateTime end, OffsetDateTime cityNow) {
        db.sql("""
                        INSERT INTO runs (run_key, city_url, run_id, generation, status, starts_at, ends_at,
                                          seconds_per_minute, city_anchor, real_anchor)
                        VALUES (?, 'http://city.test', ?, 1, ?, ?, ?, 9, ?, now())""")
                .params(runKey, runId, status, start, end, cityNow).update();
    }

    private long insertCase(String runKey, String cityCaseId, String type, String status, String outcome,
                            OffsetDateTime openedAt, OffsetDateTime closedAt, long cashedOut, long outOfSight,
                            String callerRelation) {
        return db.sql("""
                        INSERT INTO cases (run_key, city_case_id, type, status, outcome, opened_at, closed_at,
                                           cashed_out, out_of_sight, caller_relation)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id""")
                .params(java.util.Arrays.asList(runKey, cityCaseId, type, status, outcome, openedAt, closedAt,
                        cashedOut, outOfSight, callerRelation))
                .query(Long.class).single();
    }

    private void insertMessage(String runKey, long n, long caseId, String messageId, String bank,
                               OffsetDateTime at, String customerName, List<String> accounts, String text,
                               String fileId, String fileName) throws Exception {
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("id", messageId);
        payload.put("bank", bank);
        payload.put("at", at.toString());
        payload.put("text", text);
        payload.put("customer", Map.of("id", "C-" + messageId, "name", customerName, "accounts", accounts));
        if (fileId != null) {
            payload.put("attachments", List.of(Map.of("id", fileId, "name", fileName)));
        }
        db.sql("""
                        INSERT INTO inbox_events (run_key, n, kind, payload, processed_at)
                        VALUES (?, ?, 'MESSAGE', ?::jsonb, now())""")
                .params(runKey, n, JSON.writeValueAsString(payload)).update();
        db.sql("INSERT INTO case_messages (run_key, message_id, case_id, in_city) VALUES (?, ?, ?, true)")
                .params(runKey, messageId, caseId).update();
    }

    private void insertFileRead(String runKey, String fileId, String result, List<String> notes) throws Exception {
        String resJson = JSON.writeValueAsString(Map.of("result", result, "notes", notes));
        db.sql("INSERT INTO files_read (run_key, file_id, sha256, result) VALUES (?, ?, 'abc', ?::jsonb)")
                .params(runKey, fileId, resJson).update();
    }

    private void insertTheft(String runKey, long caseId, String ref, OffsetDateTime at, long amount,
                             String fromAccount, String fromBank, String toAccount, String toBank, String victimId) {
        db.sql("""
                        INSERT INTO case_thefts (run_key, case_id, ref, at, amount, from_account, from_bank,
                                                 to_account, to_bank, victim_id)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(runKey, caseId, ref, at, amount, fromAccount, fromBank, toAccount, toBank, victimId).update();
    }

    private void insertAccount(String runKey, long caseId, String accountId, String role, String bank,
                               String owner, String accountType, long received, long held, String level) {
        db.sql("""
                        INSERT INTO case_accounts (run_key, case_id, account_id, role, bank, owner, account_type,
                                                   received, held, level)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(java.util.Arrays.asList(runKey, caseId, accountId, role, bank, owner, accountType,
                        received, held, level)).update();
    }

    private void insertFlow(String runKey, long caseId, String ref, String from, String to, String toBank,
                            long amount, OffsetDateTime at) {
        db.sql("""
                        INSERT INTO case_flows (run_key, case_id, ref, from_account, to_account, to_bank, amount, at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(runKey, caseId, ref, from, to, toBank, amount, at).update();
    }

    private void insertFreeze(String runKey, String freezeId, long caseId, String accountId, long amount,
                              String kind, String basis, String status, OffsetDateTime frozenAt, OffsetDateTime endsAt) {
        db.sql("""
                        INSERT INTO freezes (run_key, freeze_id, case_id, account_id, amount, kind, basis,
                                             status, frozen_at, ends_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(java.util.Arrays.asList(runKey, freezeId, caseId, accountId, amount, kind, basis,
                        status, frozenAt, endsAt)).update();
    }

    private long insertStep(String runKey, long caseId, OffsetDateTime at, String kind, String title,
                            String result, String state) {
        return db.sql("""
                        INSERT INTO case_steps (run_key, case_id, at, kind, title, result, state)
                        VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id""")
                .params(runKey, caseId, at, kind, title, result, state).query(Long.class).single();
    }

    private void insertDecision(String runKey, long caseId, long stepId, String action, String accountId,
                                Long amount, String level, int score, String signalsJson, String docId,
                                String quote, String evidenceJson, String unsureJson, OffsetDateTime at,
                                String reason) {
        db.sql("""
                        INSERT INTO decisions (run_key, case_id, step_id, action, account_id, amount, level, score,
                                               signals, document_id, quote, evidence, unsure, decided_at, reason)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?::jsonb, ?::jsonb, ?, ?)""")
                .params(java.util.Arrays.asList(runKey, caseId, stepId, action, accountId, amount, level, score,
                        signalsJson, docId, quote, evidenceJson, unsureJson, at, reason)).update();
    }

    private void insertReply(String runKey, long caseId, String intentKey, String messageId, String text,
                             OffsetDateTime at) {
        db.sql("""
                        INSERT INTO replies (run_key, case_id, intent_key, message_id, text, state, at)
                        VALUES (?, ?, ?, ?, ?, 'DONE', ?)""")
                .params(runKey, caseId, intentKey, messageId, text, at).update();
    }

    private void insertLlmCall(String runKey, long caseId, String messageId, String purpose, double cost) {
        db.sql("""
                        INSERT INTO llm_calls (run_key, case_id, message_id, purpose, model, tokens_in, tokens_out, cost)
                        VALUES (?, ?, ?, ?, 'gemini-test', 100, 50, ?)""")
                .params(runKey, caseId, messageId, purpose, cost).update();
    }

    private static JsonNode json(HttpResponse<String> res) throws Exception {
        return JSON.readTree(res.body());
    }

    private static JsonNode findByField(JsonNode array, String field, String value) {
        for (JsonNode item : array) {
            if (value.equals(item.path(field).asText())) {
                return item;
            }
        }
        throw new AssertionError("No element with " + field + "=" + value + " in " + array);
    }

    private static boolean containsId(JsonNode array, String id) {
        for (JsonNode item : array) {
            if (id.equals(item.path("id").asText())) {
                return true;
            }
        }
        return false;
    }

    private static String encode(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
    }

    private final class Client {
        private final HttpClient http = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

        HttpResponse<String> get(String path) throws Exception {
            var req = HttpRequest.newBuilder(uri(path)).GET().build();
            return http.send(req, HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> post(String path, Object body) throws Exception {
            return postRaw(path, body, true);
        }

        HttpResponse<String> postRaw(String path, Object body, boolean csrf) throws Exception {
            var b = HttpRequest.newBuilder(uri(path));
            if (csrf) b.header("X-Requested-With", "portal");
            if (body != null) {
                b.header("Content-Type", "application/json");
                b.POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
            } else {
                b.POST(HttpRequest.BodyPublishers.noBody());
            }
            return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> put(String path, Object body) throws Exception {
            var req = HttpRequest.newBuilder(uri(path))
                    .header("X-Requested-With", "portal")
                    .header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)))
                    .build();
            return http.send(req, HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> delete(String path) throws Exception {
            var req = HttpRequest.newBuilder(uri(path))
                    .header("X-Requested-With", "portal")
                    .DELETE()
                    .build();
            return http.send(req, HttpResponse.BodyHandlers.ofString());
        }

        private URI uri(String path) {
            return URI.create("http://127.0.0.1:" + port + path);
        }
    }
}
