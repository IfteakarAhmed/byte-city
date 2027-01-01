package com.goldenhour;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.goldenhour.city.NewAction;
import com.goldenhour.engine.ActionLog;
import com.goldenhour.engine.CaseRef;
import com.goldenhour.engine.CaseRunner;
import com.goldenhour.engine.Cases;
import com.goldenhour.engine.Intent;
import com.goldenhour.engine.Timers;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Needs Postgres from docker-compose (port 5433). The city is a fake on a local port. */
class ReliabilityTest {
    private static final String SERVER = "jdbc:postgresql://localhost:5433/";
    private static final String PASSWORD = System.getenv().getOrDefault("POSTGRES_PASSWORD", "goldenhour");

    private final HttpClient http = HttpClient.newHttpClient();
    private FakeCity city;
    private ConfigurableApplicationContext app;

    @BeforeAll
    static void createDatabase() throws SQLException {
        try (Connection c = DriverManager.getConnection(SERVER + "goldenhour", "goldenhour", PASSWORD);
             Statement s = c.createStatement()) {
            if (!s.executeQuery("SELECT 1 FROM pg_database WHERE datname = 'goldenhour_test'").next()) {
                s.execute("CREATE DATABASE goldenhour_test");
            }
        }
    }

    @BeforeEach
    void cleanSlate() throws Exception {
        try (Connection c = DriverManager.getConnection(SERVER + "goldenhour_test", "goldenhour", PASSWORD);
             Statement s = c.createStatement()) {
            s.execute("DROP SCHEMA public CASCADE");
            s.execute("CREATE SCHEMA public");
        }
        city = new FakeCity();
    }

    @AfterEach
    void stop() {
        if (app != null) {
            app.close();
        }
        city.close();
    }

    @Test
    void sameEventTwiceIsSavedOnce() {
        start("1s");
        assertEquals(401, post(event("R-1", 1, "MESSAGE"), "wrong-key"));
        runStarted("R-1");
        ObjectNode message = message("R-1", 3, "MSG-1");

        assertEquals(200, post(message));
        assertEquals(200, post(message));

        await(() -> count("inbox_events WHERE processed_at IS NOT NULL") == 3);
        assertEquals(3, count("inbox_events"));
        assertEquals(1, count("cases"));
        assertEquals(1, counter("duplicates_ignored"));
    }

    @Test
    void healthAnswers() throws Exception {
        start("1s");
        var answer = http.send(HttpRequest.newBuilder(url("/health")).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, answer.statusCode());
    }

    @Test
    void restartAdoptsTheActionTheCityAlreadyHas() {
        killWhileSending(FakeCity.Next.HANG_BUT_DONE);

        start("1s");

        await(() -> count("actions WHERE state = 'SENT' AND action_id = 'A-1'") == 1);
        assertEquals(1, city.actions().size());
        assertEquals(1, city.posts().size(), "nothing was sent again");
        assertEquals(1, counter("restarts"));
        assertEquals(1, counter("unknown_resolved"));
    }

    @Test
    void restartResendsWithTheSameKeyWhenTheCityHasNothing() {
        killWhileSending(FakeCity.Next.HANG_NOT_DONE);

        start("1s");

        await(() -> count("actions WHERE state = 'SENT' AND action_id = 'A-1'") == 1);
        assertEquals(2, city.posts().size());
        assertEquals(city.posts().get(0).key(), city.posts().get(1).key());
        assertEquals(1, city.actions().size());
    }

    // Leaves the database as a killed process would: a row SENT, with no action id.
    private void killWhileSending(FakeCity.Next next) {
        start("1s");
        runStarted("R-1");
        CaseRef ref = caseFor("R-1", 3, "MSG-1");
        city.script.add(next);
        actions().plan(ref, watch("WATCH:XX-1:1"));
        await(() -> city.posts().size() == 1);
        app.close();
        sql("UPDATE actions SET state = 'SENT', uncertain = false, action_id = NULL, next_try_at = now()");
    }

    @Test
    void resultWithUnknownActionIdIsMatchedAfterA504() {
        start("60s");
        runStarted("R-1");
        CaseRef ref = caseFor("R-1", 3, "MSG-1");
        city.script.add(FakeCity.Next.TIMEOUT_BUT_DONE);

        plan(ref, freeze("FREEZE:XX-1:1"));
        assertEquals(1, count("actions WHERE state = 'UNKNOWN' AND action_id IS NULL"));

        ObjectNode result = event("R-1", 4, "ACTION_RESULT").put("action_id", "A-1");
        result.putObject("result").put("status", "ACCEPTED").put("freeze_id", "FZ-1").put("kind", "PERMANENT");
        post(result);

        await(() -> count("actions WHERE state = 'DONE' AND action_id = 'A-1'") == 1);
        assertEquals(1, count("freezes WHERE freeze_id = 'FZ-1' AND amount = 700 AND status = 'ACTIVE'"));
        assertEquals(1, city.posts().size());
        assertEquals(1, counter("unknown_resolved"));
    }

    @Test
    void a504IsFoundInTheRunWithoutSendingAgain() {
        start("200ms");
        runStarted("R-1");
        CaseRef ref = caseFor("R-1", 3, "MSG-1");
        city.script.add(FakeCity.Next.TIMEOUT_BUT_DONE);

        plan(ref, freeze("FREEZE:XX-1:1"));

        await(() -> count("actions WHERE state = 'SENT' AND action_id = 'A-1'") == 1);
        assertEquals(1, city.posts().size());
    }

    @Test
    void aFreezeThatNeverArrivedIsCheckedThenSentWithTheSameKey() {
        start("200ms");
        runStarted("R-1");
        CaseRef ref = caseFor("R-1", 3, "MSG-1");
        city.script.add(FakeCity.Next.TIMEOUT_NOT_DONE);

        plan(ref, freeze("FREEZE:XX-1:1"));

        await(() -> count("actions WHERE type = 'LIST_REQUESTS' AND action_id = 'A-1'") == 1);
        ObjectNode listed = event("R-1", 4, "ACTION_RESULT").put("action_id", "A-1");
        listed.putObject("result").putArray("requests");
        post(listed);

        await(() -> count("actions WHERE type = 'REQUEST_FREEZE' AND state = 'SENT' AND action_id IS NOT NULL") == 1);
        List<FakeCity.Post> freezes = city.posts().stream()
                .filter(p -> p.body().path("type").asText().equals("REQUEST_FREEZE")).toList();
        assertEquals(2, freezes.size());
        assertEquals(freezes.get(0).key(), freezes.get(1).key());
        assertTrue(!freezes.get(0).body().has("channel"), "a null field is left out");
        assertEquals("XX-1", freezes.get(0).body().path("account_id").asText());
    }

    /** The request timed out, the bank has it, and the city never sends its result. */
    private void pendingAfterATimeout() {
        start("200ms");
        runStarted("R-1");
        CaseRef ref = caseFor("R-1", 3, "MSG-1");
        city.script.add(FakeCity.Next.TIMEOUT_NOT_DONE);
        plan(ref, freeze("FREEZE:XX-1:1"));
        await(() -> count("actions WHERE type = 'LIST_REQUESTS' AND action_id = 'A-1'") == 1);
        post(listed(4, "A-1", "PENDING"));
        await(() -> count("actions WHERE received_by_bank") == 1);
    }

    private ObjectNode listed(int n, String actionId, String status) {
        ObjectNode event = event("R-1", n, "ACTION_RESULT").put("action_id", actionId);
        ObjectNode request = event.putObject("result").putArray("requests").addObject().put("account_id", "XX-1")
                .put("amount", 700).put("basis", "DOC-1").put("status", status);
        if (status.equals("REJECTED")) {
            request.put("reason", "WRONG_CHANNEL");
        }
        return event;
    }

    @Test
    void aFreezeThatWasPendingAfterA504IsFoundOnTheAccountLater() {
        pendingAfterATimeout();

        ObjectNode account = FakeCity.JSON.createObjectNode().put("account_id", "XX-1").put("view", "FULL");
        account.putArray("freezes").addObject().put("freeze_id", "FZ-7").put("account_id", "XX-1").put("amount", 700)
                .put("kind", "PERMANENT").put("basis", "DOC-1").put("status", "ACTIVE");
        city.records.put("accounts/XX-1", account);

        await(() -> count("freezes WHERE freeze_id = 'FZ-7' AND amount = 700") == 1);
        assertEquals(1, count("actions WHERE type = 'REQUEST_FREEZE' AND state = 'DONE'"));
        assertEquals(1, city.posts().stream()
                .filter(p -> p.body().path("type").asText().equals("REQUEST_FREEZE")).count());
    }

    @Test
    void aRefusalAfterA504IsReadFromALaterList() {
        pendingAfterATimeout();

        // One city minute is a second here, and the bank should have answered after seven.
        await(() -> count("actions WHERE type = 'LIST_REQUESTS' AND action_id = 'A-2'") == 1);
        post(listed(5, "A-2", "REJECTED"));

        await(() -> count("actions WHERE type = 'REQUEST_FREEZE' AND state = 'REJECTED' AND reason = 'WRONG_CHANNEL'") == 1);
    }

    @Test
    void a503IsRetriedWithTheSameKey() {
        start("1s");
        runStarted("R-1");
        CaseRef ref = caseFor("R-1", 3, "MSG-1");
        city.script.add(FakeCity.Next.BUSY_503);
        city.script.add(FakeCity.Next.BUSY_503);

        plan(ref, watch("WATCH:XX-1:1"));

        await(() -> count("actions WHERE state = 'SENT' AND action_id = 'A-1'") == 1);
        assertEquals(1, city.posts().stream().map(FakeCity.Post::key).distinct().count());
        assertEquals(2, counter("bank_down_retries"));
    }

    @Test
    void fiveBanksJoiningMakeOneRun() {
        start("1s");
        List<String> banks = List.of("BCB", "DOEL", "NEON", "OHB", "SKY");

        CompletableFuture.allOf(Stream.iterate(0, i -> i < 5, i -> i + 1)
                .map(i -> CompletableFuture.runAsync(() -> post(bankJoined("R-1", i + 1, banks.get(i), "t" + i))))
                .toArray(CompletableFuture[]::new)).join();

        await(() -> count("banks WHERE connected_at IS NOT NULL") == 5);
        assertEquals(1, count("runs"));
        assertEquals(5, city.connects().stream().distinct().count());
    }

    @Test
    void aNewR1AfterTheCityRestartsIsAnotherRun() {
        start("1s");
        runStarted("R-1");
        caseFor("R-1", 3, "MSG-1");

        ObjectNode again = bankJoined("R-1", 1, "BCB", "token-2");
        assertEquals(200, post(again));
        post(message("R-1", 3, "MSG-1"));
        // The first run's join, delivered once more, stays with the first run.
        post(bankJoined("R-1", 1, "BCB", "token-1"));

        await(() -> count("cases") == 2);
        assertEquals(2, count("runs"));
        assertEquals(1, count("inbox_events WHERE run_key LIKE '%|R-1|2' AND kind = 'MESSAGE'"));
    }

    @Test
    void aNewTokenForTheSameBankBeforeTheStartIsAnotherRun() {
        start("1s");
        post(bankJoined("R-1", 1, "BCB", "token-1"));
        post(bankJoined("R-1", 2, "NEON", "token-n"));
        post(bankJoined("R-1", 1, "BCB", "token-2"));

        assertEquals(2, count("runs"));
    }

    @Test
    void twoRunsAtOnceStayApart() {
        start("1s");
        runStarted("R-1");
        runStarted("R-2");
        CaseRef first = caseFor("R-1", 3, "MSG-1");
        CaseRef second = caseFor("R-2", 3, "MSG-1");

        plan(first, watch("WATCH:XX-1:1"));
        plan(second, watch("WATCH:XX-1:1"));

        assertTrue(!first.runKey().equals(second.runKey()));
        await(() -> count("actions WHERE state = 'SENT' AND action_id IS NOT NULL") == 2);
        assertEquals(List.of("R-1", "R-2"), city.posts().stream().map(FakeCity.Post::runId).sorted().toList());
        assertEquals(2, count("cases"));
    }

    @Test
    void aGapInNumbersIsReadFromTheInbox() {
        start("1s");
        runStarted("R-1");
        city.inbox.put("R-1", List.of(bankJoined("R-1", 1, "BCB", "token-1"), started("R-1"),
                message("R-1", 3, "MSG-1"), message("R-1", 4, "MSG-2")));

        post(message("R-1", 4, "MSG-2"));

        await(() -> count("cases") == 2);
        assertEquals(1, counter("events_recovered"));
        assertEquals(1, count("runs"));
    }

    /** Invented people and amounts. One city minute is one second, and the run lasts 18 minutes. */
    @Test
    void aTheftGoesFromMessageToClosedCaseAcrossARestart() {
        String night = city.cityTime.minusMinutes(5).toString();
        city.records.put("transfers/TX-77", json("""
                {"ref":"TX-77","at":"%s","amount":9000,"memo":"","from_account":"NB-77001","from_bank":"NEON",
                 "to_account":"NB-77002","to_bank":"NEON"}""".formatted(night)));
        account("NB-77001", 500, "2019-02-03", "OUT", "NB-77002", night, 9000);
        account("NB-77002", 9100, "2026-12-20", "IN", "NB-77001", night, 9000);
        start("1s");
        post(bankJoined("R-1", 1, "BCB", "token-1"));
        post(started("R-1").put("ends_at", city.cityTime.plusMinutes(18).toString()));
        ObjectNode message = message("R-1", 3, "MSG-1").put("transfer_ref", "TX-77")
                .put("text", "someone stole my money by fraud");
        message.putObject("customer").put("id", "C-NB-77001").putArray("accounts").add("NB-77001");
        post(message);

        await(() -> count("actions WHERE action_id IS NOT NULL") == 2);
        assertEquals(List.of("ASK_CALLER", "WATCH_ACCOUNT"), sentTypes());
        app.close();
        start("1s");
        ObjectNode answer = event("R-1", 4, "ACTION_RESULT").put("action_id", idOf("ASK_CALLER"));
        answer.putObject("result").put("status", "AVAILABLE").put("evidence_id", "ST-1")
                .put("text", "a man called me and asked for the code");
        post(answer);

        await(() -> count("actions WHERE type = 'REQUEST_FREEZE' AND action_id IS NOT NULL") == 1);
        assertEquals("NB-M03", city.posts().getLast().body().path("basis").asText());
        ObjectNode accepted = event("R-1", 5, "ACTION_RESULT").put("action_id", idOf("REQUEST_FREEZE"));
        accepted.putObject("result").put("status", "ACCEPTED").put("freeze_id", "FZ-1").put("kind", "PERMANENT");
        post(accepted);
        post(accepted);

        // The timeline is written just after the case is closed.
        await(() -> count("cases WHERE status = 'CLOSED' AND outcome = 'RECOVERED'") == 1
                && count("case_steps WHERE kind = 'CLOSE'") == 1);
        assertEquals(List.of("ASK_CALLER", "REQUEST_FREEZE", "WATCH_ACCOUNT"), sentTypes());
        assertEquals(1, city.replies.size());
        assertEquals(1, city.closings.size());
        assertEquals(1, count("case_steps WHERE kind = 'CLOSE'"));
        assertEquals(1, count("decisions WHERE action = 'FREEZE' AND level = 'HIGH' AND quote IS NOT NULL"));
    }

    private void account(String id, long balance, String opened, String direction, String other, String at, long amount) {
        city.records.put("accounts/" + id, json("""
                {"account_id":"%s","bank":"NEON","view":"FULL","type":"PERSONAL","opened":"%s","monthly":[],
                 "customer_id":"C-%s","owner":"Invented","phone":"none","sim_changed":null,"balance":%d,"freezes":[]}"""
                .formatted(id, opened, id, balance)));
        String earlier = city.cityTime.minusMonths(2).toString();
        city.records.put("accounts/" + id + "/transfers", json("""
                {"account_id":"%s","transfers":[
                 {"ref":"TX-77","at":"%s","dir":"%s","amount":%d,"other_bank":"NEON","other":"%s","memo":""},
                 {"ref":"TX-1%s","at":"%s","dir":"OUT","amount":50,"other_bank":"CASH","other":"CASH","memo":""}]}"""
                .formatted(id, at, direction, amount, other, id, earlier)));
    }

    private static com.fasterxml.jackson.databind.JsonNode json(String text) {
        try {
            return FakeCity.JSON.readTree(text);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private List<String> sentTypes() {
        return city.posts().stream().map(p -> p.body().path("type").asText()).sorted().toList();
    }

    private String idOf(String type) {
        return db().sql("SELECT action_id FROM actions WHERE type = ?").param(type).query(String.class).single();
    }

    @Test
    void aTimerFiresAtItsCityTime() {
        start("1s");
        runStarted("R-1");
        CaseRef ref = caseFor("R-1", 3, "MSG-1");

        // One city minute is one second here.
        app.getBean(Timers.class).set(ref, "check", city.cityTime.plusMinutes(2));

        assertEquals(0, count("timers WHERE fired_at IS NOT NULL"));
        await(() -> count("timers WHERE fired_at IS NOT NULL") == 1);
    }

    // Helpers

    private void start(String unknownDelay) {
        app = SpringApplication.run(GoldenHourApplication.class,
                "--server.port=0", "--server.address=127.0.0.1",
                "--city.url=" + city.url(), "--city.key=test-key", "--city.retry-delay=10ms",
                "--spring.datasource.url=" + SERVER + "goldenhour_test",
                "--spring.datasource.password=" + PASSWORD,
                "--engine.tick=100ms", "--engine.unknown-delay=" + unknownDelay,
                // No test ever reaches a real model.
                "--llm.gemini-key=", "--llm.backup-key=");
    }

    private URI url(String path) {
        return URI.create("http://127.0.0.1:" + app.getEnvironment().getProperty("local.server.port") + path);
    }

    private int post(ObjectNode event) {
        return post(event, "test-key");
    }

    private int post(ObjectNode event, String key) {
        try {
            var request = HttpRequest.newBuilder(url("/events")).timeout(Duration.ofSeconds(5))
                    .header("Authorization", "Bearer " + key)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(event.toString())).build();
            return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (IOException | InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private ObjectNode event(String runId, int n, String kind) {
        return FakeCity.JSON.createObjectNode().put("run_id", runId).put("n", n).put("kind", kind)
                .put("at", city.cityTime.toString());
    }

    private ObjectNode bankJoined(String runId, int n, String bank, String token) {
        return event(runId, n, "BANK_JOINED").put("bank", bank).put("token", token);
    }

    private ObjectNode started(String runId) {
        return event(runId, 2, "RUN_STARTED").put("starts_at", city.cityTime.toString())
                .put("ends_at", city.cityTime.plusHours(1).toString()).put("seconds_per_minute", 1);
    }

    private ObjectNode message(String runId, int n, String id) {
        return event(runId, n, "MESSAGE").put("id", id).put("bank", "BCB").put("text", "someone stole my money");
    }

    private void runStarted(String runId) {
        post(bankJoined(runId, 1, "BCB", "token-1"));
        post(started(runId));
    }

    /** A case that only holds what the test plans: no message was routed to it, so it decides nothing itself. */
    private CaseRef caseFor(String runId, int n, String messageId) {
        CaseRef ref = app.getBean(Cases.class).forMessage(city.url() + "|" + runId + "|1", messageId);
        post(message(runId, n, messageId));
        await(() -> count("inbox_events WHERE processed_at IS NULL") == 0);
        return ref;
    }

    private ActionLog actions() {
        return app.getBean(ActionLog.class);
    }

    private void plan(CaseRef ref, Intent intent) {
        actions().plan(ref, intent);
        app.getBean(CaseRunner.class).run(ref);
    }

    private static Intent watch(String key) {
        return new Intent(key, new NewAction.WatchAccount("XX-1", 10));
    }

    private static Intent freeze(String key) {
        return new Intent(key, new NewAction.RequestFreeze("XX-1", 700, "DOC-1", List.of("TX-1"), null));
    }

    private JdbcClient db() {
        return app.getBean(JdbcClient.class);
    }

    private void sql(String statement) {
        try (Connection c = DriverManager.getConnection(SERVER + "goldenhour_test", "goldenhour", PASSWORD);
             Statement s = c.createStatement()) {
            s.execute(statement);
        } catch (SQLException e) {
            throw new AssertionError(e);
        }
    }

    private long count(String from) {
        return db().sql("SELECT count(*) FROM " + from).query(Long.class).single();
    }

    private long counter(String name) {
        return db().sql("SELECT coalesce(sum(value), 0) FROM counters WHERE name = ?")
                .param(name).query(Long.class).single();
    }

    private void await(BooleanSupplier condition) {
        long end = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > end) {
                throw new AssertionError("timed out; actions: " + db().sql(
                        "SELECT type, state, action_id, reason FROM actions").query().listOfRows());
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }
    }
}
