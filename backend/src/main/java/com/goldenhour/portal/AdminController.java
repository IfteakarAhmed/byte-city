package com.goldenhour.portal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.CityJson;
import com.goldenhour.engine.Counters;
import com.goldenhour.explain.Words;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
class AdminController {
    private final PortalAuth auth;
    private final RunLookup runs;
    private final CaseQueries cases;
    private final Counters counters;
    private final JdbcClient db;

    AdminController(PortalAuth auth, RunLookup runs, CaseQueries cases, Counters counters, JdbcClient db) {
        this.auth = auth;
        this.runs = runs;
        this.cases = cases;
        this.counters = counters;
        this.db = db;
    }

    record BankRow(String bank, String name, String status, String officer, String email,
                   OffsetDateTime requestedAt, int cases) {
    }

    record ActivityItem(OffsetDateTime at, String caseId, String bank, String text) {
    }

    record FailureItem(OffsetDateTime at, String caseId, String bank, String what, String state, String next) {
    }

    record HealthDto(long duplicatesIgnored, long eventsRecovered, long bankDownRetries,
                     long unknownResolved, long restarts, List<FailureItem> failures) {
    }

    record PurposeCost(String purpose, int calls, double cost) {
    }

    record CaseCost(String id, int calls, double cost) {
    }

    record CostsDto(double total, int calls, double perCase, List<PurposeCost> byPurpose, List<CaseCost> cases) {
    }

    private record BankUser(String name, String email, String status, OffsetDateTime createdAt) {
    }

    @GetMapping("/banks")
    List<BankRow> banks(HttpServletRequest request) {
        auth.requireAdmin(request);
        String latestRun = runs.resolve(null).map(RunLookup.Row::runKey).orElse(null);
        List<BankRow> out = new ArrayList<>();
        for (String code : Banks.CODES) {
            out.add(bankRow(code, latestRun));
        }
        return out;
    }

    @PostMapping("/banks/{bank}/approve")
    BankRow approve(@PathVariable("bank") String bank, HttpServletRequest request) {
        auth.requireAdmin(request);
        return updateBankStatus(bank, "APPROVED");
    }

    @PostMapping("/banks/{bank}/suspend")
    BankRow suspend(@PathVariable("bank") String bank, HttpServletRequest request) {
        auth.requireAdmin(request);
        return updateBankStatus(bank, "SUSPENDED");
    }

    @GetMapping("/activity")
    List<ActivityItem> activity(@RequestParam(value = "run", required = false) String runKey,
                                HttpServletRequest request) {
        auth.requireAdmin(request);
        Optional<RunLookup.Row> run = runs.resolve(runKey);
        if (run.isEmpty()) {
            return List.of();
        }
        String rk = run.get().runKey();
        return db.sql("""
                        SELECT s.at, s.case_id, c.city_case_id, s.title, d.account_id AS dec_account,
                               (SELECT ca.bank FROM case_accounts ca
                                WHERE ca.run_key = s.run_key AND ca.case_id = s.case_id AND ca.account_id = d.account_id
                                LIMIT 1) AS dec_bank,
                               (SELECT e.payload ->> 'bank' FROM case_messages cm
                                JOIN inbox_events e ON e.run_key = cm.run_key AND e.kind = 'MESSAGE'
                                 AND e.payload ->> 'id' = cm.message_id
                                WHERE cm.run_key = s.run_key AND cm.case_id = s.case_id
                                ORDER BY e.n ASC LIMIT 1) AS msg_bank
                        FROM case_steps s
                        JOIN cases c ON c.id = s.case_id AND c.run_key = s.run_key
                        LEFT JOIN decisions d ON d.step_id = s.id AND d.run_key = s.run_key
                        WHERE s.run_key = ?
                        ORDER BY s.at DESC, s.id DESC
                        LIMIT 200""")
                .param(rk)
                .query((rs, i) -> {
                    String bank = rs.getString("dec_bank");
                    if (!Banks.isKnown(bank)) {
                        bank = Banks.fromAccount(rs.getString("dec_account"));
                    }
                    if (!Banks.isKnown(bank)) {
                        bank = rs.getString("msg_bank");
                    }
                    if (!Banks.isKnown(bank)) {
                        bank = "BCB";
                    }
                    String caseId = CaseQueries.displayId(rs.getLong("case_id"), rs.getString("city_case_id"));
                    return new ActivityItem(rs.getObject("at", OffsetDateTime.class), caseId, bank,
                            rs.getString("title"));
                }).list();
    }

    @GetMapping("/health")
    HealthDto health(@RequestParam(value = "run", required = false) String runKey,
                     HttpServletRequest request) {
        auth.requireAdmin(request);
        Optional<RunLookup.Row> run = runs.resolve(runKey);
        if (run.isEmpty()) {
            return new HealthDto(0, 0, 0, 0, 0, List.of());
        }
        String rk = run.get().runKey();
        long dup = counters.value(rk, Counters.DUPLICATES_IGNORED);
        long rec = counters.value(rk, Counters.EVENTS_RECOVERED);
        long ret = counters.value(rk, Counters.BANK_DOWN_RETRIES);
        long unk = counters.value(rk, Counters.UNKNOWN_RESOLVED);
        long res = counters.value(rk, Counters.RESTARTS);

        List<FailureItem> failures = db.sql("""
                        SELECT a.id, a.case_id, c.city_case_id, a.type, a.request::text AS req, a.state,
                               a.attempts, a.uncertain, a.received_by_bank, a.reason,
                               coalesce(a.city_sent_at, a.created_at) AS at,
                               EXISTS (SELECT 1 FROM actions ch WHERE ch.checks_action = a.id) AS was_checked,
                               (SELECT e.payload ->> 'bank' FROM case_messages cm
                                JOIN inbox_events e ON e.run_key = cm.run_key AND e.kind = 'MESSAGE'
                                 AND e.payload ->> 'id' = cm.message_id
                                WHERE cm.run_key = a.run_key AND cm.case_id = a.case_id
                                ORDER BY e.n ASC LIMIT 1) AS msg_bank
                        FROM actions a
                        JOIN cases c ON c.id = a.case_id AND c.run_key = a.run_key
                        WHERE a.run_key = ?
                          AND a.checks_action IS NULL
                          AND (a.attempts > 1 OR a.uncertain = true OR a.state = 'UNKNOWN'
                               OR a.state = 'REJECTED'
                               OR EXISTS (SELECT 1 FROM actions ch WHERE ch.checks_action = a.id))
                        ORDER BY coalesce(a.city_sent_at, a.created_at) DESC, a.id DESC
                        LIMIT 200""")
                .param(rk)
                .query((rs, i) -> {
                    String caseId = CaseQueries.displayId(rs.getLong("case_id"), rs.getString("city_case_id"));
                    JsonNode req = parseTree(rs.getString("req"));
                    String bank = Banks.fromAccount(req.path("account_id").asText(null));
                    if (!Banks.isKnown(bank)) {
                        bank = rs.getString("msg_bank");
                    }
                    if (!Banks.isKnown(bank)) {
                        bank = "BCB";
                    }
                    String bankName = Words.bank(bank);
                    String actionState = rs.getString("state");
                    int attempts = rs.getInt("attempts");
                    boolean uncertain = rs.getBoolean("uncertain");
                    boolean wasChecked = rs.getBoolean("was_checked");
                    boolean receivedByBank = rs.getBoolean("received_by_bank");
                    String reason = rs.getString("reason");

                    String what;
                    String state;
                    String next;
                    if ("REJECTED".equals(actionState)) {
                        what = bankName + " refused the request" + (reason == null ? "" : " (" + reason + ")");
                        state = "FAILED";
                        next = "Recorded refusal and stopped duplicate attempts";
                    } else if (wasChecked || uncertain || "UNKNOWN".equals(actionState) || receivedByBank) {
                        what = bankName + " did not answer";
                        if ("DONE".equals(actionState) || receivedByBank) {
                            state = "RECOVERED";
                            next = "Found the request, no second freeze";
                        } else {
                            state = "RETRYING";
                            next = "Checking bank requests before resending with the same key";
                        }
                    } else {
                        what = bankName + " was unavailable (" + attempts + " attempts)";
                        if ("DONE".equals(actionState)) {
                            state = "RECOVERED";
                            next = "Succeeded after retrying with the same key";
                        } else {
                            state = "RETRYING";
                            next = "Retrying with the same key";
                        }
                    }
                    return new FailureItem(rs.getObject("at", OffsetDateTime.class), caseId, bank, what, state, next);
                }).list();

        return new HealthDto(dup, rec, ret, unk, res, failures);
    }

    @GetMapping("/costs")
    CostsDto costs(@RequestParam(value = "run", required = false) String runKey,
                   HttpServletRequest request) {
        auth.requireAdmin(request);
        Optional<RunLookup.Row> run = runs.resolve(runKey);
        if (run.isEmpty()) {
            return new CostsDto(0.0, 0, 0.0, List.of(), List.of());
        }
        String rk = run.get().runKey();

        List<PurposeCost> byPurpose = db.sql("""
                        SELECT purpose, count(*) AS calls, coalesce(sum(cost), 0) AS total_cost
                        FROM llm_calls WHERE run_key = ?
                        GROUP BY purpose ORDER BY total_cost DESC, purpose ASC""")
                .param(rk)
                .query((rs, i) -> new PurposeCost(rs.getString("purpose"), rs.getInt("calls"),
                        toDouble(rs.getBigDecimal("total_cost"))))
                .list();

        List<CaseCost> byCase = db.sql("""
                        SELECT resolved.case_id, c.city_case_id, count(*) AS calls,
                               coalesce(sum(resolved.cost), 0) AS total_cost
                        FROM (
                            SELECT coalesce(l.case_id, cm.case_id) AS case_id, l.cost
                            FROM llm_calls l
                            LEFT JOIN case_messages cm
                              ON l.case_id IS NULL AND cm.run_key = l.run_key AND cm.message_id = l.message_id
                            WHERE l.run_key = ?
                        ) resolved
                        JOIN cases c ON c.id = resolved.case_id AND c.run_key = ?
                        WHERE resolved.case_id IS NOT NULL
                        GROUP BY resolved.case_id, c.city_case_id
                        ORDER BY total_cost DESC, resolved.case_id ASC""")
                .params(rk, rk)
                .query((rs, i) -> new CaseCost(
                        CaseQueries.displayId(rs.getLong("case_id"), rs.getString("city_case_id")),
                        rs.getInt("calls"),
                        toDouble(rs.getBigDecimal("total_cost"))
                )).list();

        double total = byPurpose.stream().mapToDouble(PurposeCost::cost).sum();
        int totalCalls = byPurpose.stream().mapToInt(PurposeCost::calls).sum();
        int caseCount = db.sql("SELECT count(*) FROM cases WHERE run_key = ?")
                .param(rk).query(Integer.class).single();
        double perCase = caseCount > 0 ? total / caseCount : 0.0;
        return new CostsDto(total, totalCalls, perCase, byPurpose, byCase);
    }

    private BankRow updateBankStatus(String rawBank, String newStatus) {
        String code = rawBank == null ? "" : rawBank.trim().toUpperCase(Locale.ROOT);
        if (!Banks.isKnown(code)) {
            throw new PortalException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Unknown bank.");
        }
        int updated = db.sql("UPDATE users SET status = ? WHERE role = 'BANK' AND bank = ?")
                .params(newStatus, code).update();
        if (updated == 0) {
            throw new PortalException(HttpStatus.NOT_FOUND, "NOT_FOUND",
                    "This bank has not requested portal access yet.");
        }
        String latestRun = runs.resolve(null).map(RunLookup.Row::runKey).orElse(null);
        return bankRow(code, latestRun);
    }

    private BankRow bankRow(String code, String latestRun) {
        Optional<BankUser> user = db.sql("""
                        SELECT name, email, status, created_at FROM users
                        WHERE role = 'BANK' AND bank = ?
                        ORDER BY id DESC LIMIT 1""")
                .param(code)
                .query((rs, i) -> new BankUser(rs.getString("name"), rs.getString("email"),
                        rs.getString("status"), rs.getObject("created_at", OffsetDateTime.class)))
                .optional();
        int caseCount = latestRun == null ? 0 : cases.countForBank(latestRun, code);
        if (user.isEmpty()) {
            return new BankRow(code, Banks.name(code), "NOT_JOINED", null, null, null, caseCount);
        }
        BankUser u = user.get();
        return new BankRow(code, Banks.name(code), u.status(), u.name(), u.email(), u.createdAt(), caseCount);
    }

    private static JsonNode parseTree(String json) {
        if (json == null || json.isBlank()) {
            return CityJson.MAPPER.createObjectNode();
        }
        try {
            return CityJson.MAPPER.readTree(json);
        } catch (JsonProcessingException e) {
            return CityJson.MAPPER.createObjectNode();
        }
    }

    private static double toDouble(BigDecimal bd) {
        return bd == null ? 0.0 : bd.doubleValue();
    }
}
