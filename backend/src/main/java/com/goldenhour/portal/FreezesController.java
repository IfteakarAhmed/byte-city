package com.goldenhour.portal;

import com.goldenhour.explain.Words;
import jakarta.servlet.http.HttpServletRequest;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/freezes")
class FreezesController {
    private final PortalAuth auth;
    private final RunLookup runs;
    private final JdbcClient db;

    FreezesController(PortalAuth auth, RunLookup runs, JdbcClient db) {
        this.auth = auth;
        this.runs = runs;
        this.db = db;
    }

    record FreezeItem(String id, String bank, String account, long amount, String kind, String status,
                      OffsetDateTime endsAt, String caseId, OffsetDateTime at) {
    }

    @GetMapping
    List<FreezeItem> list(@RequestParam(value = "run", required = false) String runKey,
                          HttpServletRequest request) {
        PortalUser user = auth.requireApproved(request);
        Optional<RunLookup.Row> run = runs.resolve(runKey);
        if (run.isEmpty()) {
            return List.of();
        }
        String rk = run.get().runKey();
        return db.sql("""
                        SELECT f.freeze_id, f.case_id, c.city_case_id, f.account_id, ca.bank AS account_bank,
                               f.amount, f.kind, f.status, f.ends_at, f.frozen_at, c.opened_at
                        FROM freezes f
                        JOIN cases c ON c.id = f.case_id AND c.run_key = f.run_key
                        LEFT JOIN case_accounts ca ON ca.run_key = f.run_key AND ca.case_id = f.case_id
                            AND ca.account_id = f.account_id
                        WHERE f.run_key = ?
                        ORDER BY coalesce(f.frozen_at, c.opened_at) DESC, f.freeze_id DESC""")
                .param(rk)
                .query((rs, i) -> {
                    String accountId = rs.getString("account_id");
                    String bank = rs.getString("account_bank");
                    if (bank == null || bank.isBlank()) {
                        bank = Banks.fromAccount(accountId);
                    }
                    String cityCaseId = rs.getString("city_case_id");
                    long internalCaseId = rs.getLong("case_id");
                    String displayCaseId = CaseQueries.displayId(internalCaseId, cityCaseId);
                    String kind = rs.getString("kind");
                    OffsetDateTime at = rs.getObject("frozen_at", OffsetDateTime.class);
                    if (at == null) {
                        at = rs.getObject("opened_at", OffsetDateTime.class);
                    }
                    return new FreezeItem(rs.getString("freeze_id"), bank, Words.account(accountId),
                            rs.getLong("amount"), kind == null ? "PERMANENT" : kind, rs.getString("status"),
                            rs.getObject("ends_at", OffsetDateTime.class), displayCaseId, at);
                }).list().stream()
                .filter(f -> user.isAdmin() || user.bank().equals(f.bank()))
                .toList();
    }
}
