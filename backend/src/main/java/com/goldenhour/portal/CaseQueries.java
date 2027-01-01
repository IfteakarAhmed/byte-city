package com.goldenhour.portal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.CityJson;
import com.goldenhour.explain.Words;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Builds case list, detail, masking, linked-case, and correction views from Postgres. */
@Component
class CaseQueries {
    private static final Set<String> HOLDING_FREEZE = Set.of("STARTING", "ACTIVE", "UNDER_REVIEW");
    private static final Set<String> NON_LINKING_TYPES = Set.of("BUSINESS", "AGENT");

    private final JdbcClient db;
    private final DocumentLibrary docs;

    CaseQueries(JdbcClient db, DocumentLibrary docs) {
        this.db = db;
        this.docs = docs;
    }

    // Response DTOs matching docs/portal-api.md

    record Summary(long reported, long frozen, long moving, long cashedOut, int protectedCount,
                   int openCount, int urgentCount, int unsureCount) {
    }

    record CaseListItem(String id, String runKey, String type, String title, OffsetDateTime openedAt,
                        OffsetDateTime closedAt, String status, String outcome, boolean urgent, boolean unsure,
                        long reported, long frozen, long moving, long cashedOut, List<String> banks,
                        String lastStep, OffsetDateTime lastStepAt, double llmCost) {
    }

    record CasesResponse(Summary summary, List<CaseListItem> cases) {
    }

    record CallerFile(String id, String name, String result, List<String> notes) {
    }

    record Caller(String name, String relation, String message, List<CallerFile> files) {
    }

    record MapNode(String id, String bank, String label, String owner, String role,
                   long received, long held, long frozen, String level) {
    }

    record MapEdge(String from, String to, long amount, OffsetDateTime at, String ref) {
    }

    record MoneyMap(List<MapNode> nodes, List<MapEdge> edges) {
    }

    record SignalDto(String text, int points) {
    }

    record RuleDto(String documentId, String title, String quote) {
    }

    record EvidenceDto(String id, String kind) {
    }

    record DecisionDto(String level, int score, String reason, List<SignalDto> signals,
                       RuleDto rule, List<EvidenceDto> evidence, List<String> unsure) {
    }

    record StepDto(long id, OffsetDateTime at, String kind, String title, String result,
                   String state, DecisionDto decision) {
    }

    record FreezeDto(String id, String bank, String account, long amount, String kind,
                     String status, OffsetDateTime endsAt) {
    }

    record LinkedCaseDto(String id, String reason) {
    }

    record ReplyDto(OffsetDateTime at, String text) {
    }

    record LlmDto(double cost, int calls) {
    }

    record CorrectionDto(long stepId, String note) {
    }

    record CaseDetail(String id, String runKey, String type, String title, OffsetDateTime openedAt,
                      OffsetDateTime closedAt, String status, String outcome, boolean urgent,
                      long reported, long frozen, long moving, long cashedOut, List<String> banks,
                      String lastStep, OffsetDateTime lastStepAt, double llmCost,
                      String sentence, Caller caller, MoneyMap map, List<StepDto> steps,
                      List<FreezeDto> freezes, List<String> unsure, List<LinkedCaseDto> linkedCases,
                      List<ReplyDto> replies, String reportToBank, LlmDto llm, CorrectionDto correction) {
    }

    // Internal row records

    private record CaseRow(long id, String runKey, String cityCaseId, String type, String status, String outcome,
                           OffsetDateTime openedAt, OffsetDateTime closedAt, String messageToCaller,
                           String reportToBank, long cashedOut, long outOfSight, String callerRelation) {
        String displayId() {
            return CaseQueries.displayId(id, cityCaseId);
        }
    }

    private record AccountRow(String accountId, String role, String bank, String owner, String accountType,
                              long received, long held, String level) {
        String resolvedBank() {
            return bank != null && !bank.isBlank() ? bank : Banks.fromAccount(accountId);
        }
    }

    private record TheftRow(String ref, OffsetDateTime at, long amount, String fromAccount, String fromBank,
                            String toAccount, String toBank) {
    }

    private record FlowRow(String ref, String fromAccount, String toAccount, String toBank,
                           long amount, OffsetDateTime at) {
    }

    private record FreezeRow(String freezeId, String accountId, long amount, String kind, String status,
                             OffsetDateTime frozenAt, OffsetDateTime endsAt) {
        boolean holds() {
            return HOLDING_FREEZE.contains(status);
        }

        boolean temporary() {
            return "TEMPORARY".equals(kind);
        }
    }

    private record StepRow(long id, OffsetDateTime at, String kind, String title, String result, String state,
                           Long decisionId, String dAction, String dAccountId, String dLevel, Integer dScore,
                           String dSignals, String dDocId, String dQuote, String dEvidence, String dUnsure,
                           String dReason) {
    }

    private record LlmAgg(double cost, int calls) {
    }

    static String displayId(long id, String cityCaseId) {
        return cityCaseId != null && !cityCaseId.isBlank() ? cityCaseId : "C-" + id;
    }

    int countVisible(String runKey, PortalUser user) {
        if (user.isAdmin()) {
            return db.sql("SELECT count(*) FROM cases WHERE run_key = ?").param(runKey).query(Integer.class).single();
        }
        return countForBank(runKey, user.bank());
    }

    int countForBank(String runKey, String bank) {
        List<CaseRow> rows = loadCases(runKey);
        int count = 0;
        for (CaseRow row : rows) {
            if (involvedBanks(row).contains(bank)) {
                count++;
            }
        }
        return count;
    }

    CasesResponse list(RunLookup.Row run, String view, PortalUser user) {
        if (run == null) {
            return new CasesResponse(new Summary(0, 0, 0, 0, 0, 0, 0, 0), List.of());
        }
        List<CaseRow> rows = loadCases(run.runKey());
        List<CaseListItem> visible = new ArrayList<>();
        long sumReported = 0;
        long sumFrozen = 0;
        long sumMoving = 0;
        long sumCashedOut = 0;
        int protectedCount = 0;
        int openCount = 0;
        int urgentCount = 0;
        int unsureCount = 0;

        for (CaseRow row : rows) {
            Built built = build(row, run);
            if (!user.isAdmin() && !built.banks.contains(user.bank())) {
                continue;
            }
            CaseListItem item = built.listItem();
            visible.add(item);
            sumReported += item.reported();
            sumFrozen += item.frozen();
            sumMoving += item.moving();
            sumCashedOut += item.cashedOut();
            protectedCount += built.protectedCount;
            if (!"CLOSED".equals(item.status())) {
                openCount++;
            }
            if (item.urgent()) {
                urgentCount++;
            }
            if (item.unsure()) {
                unsureCount++;
            }
        }

        String normalizedView = view == null || view.isBlank() ? "all" : view.trim().toLowerCase(Locale.ROOT);
        List<CaseListItem> filtered = visible.stream().filter(c -> switch (normalizedView) {
            case "urgent" -> c.urgent();
            case "unsure" -> c.unsure();
            case "open" -> !"CLOSED".equals(c.status());
            case "closed" -> "CLOSED".equals(c.status());
            default -> true;
        }).sorted(Comparator.comparing(CaseListItem::urgent, Comparator.reverseOrder())
                .thenComparing(CaseListItem::unsure, Comparator.reverseOrder())
                .thenComparing(CaseListItem::lastStepAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        Summary summary = new Summary(sumReported, sumFrozen, sumMoving, sumCashedOut,
                protectedCount, openCount, urgentCount, unsureCount);
        return new CasesResponse(summary, filtered);
    }

    CaseDetail detail(RunLookup.Row run, String requestedId, PortalUser user) {
        if (run == null) {
            throw new PortalException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Case not found.");
        }
        CaseRow row = findCase(run.runKey(), requestedId);
        Built built = build(row, run);
        if (!user.isAdmin() && !built.banks.contains(user.bank())) {
            throw new PortalException(HttpStatus.FORBIDDEN, "NOT_ALLOWED",
                    "This case does not involve your bank.");
        }

        boolean showCaller = user.isAdmin() || canSeeCaller(row, built, user.bank());
        Caller caller = showCaller ? buildCaller(row, built) : null;
        MoneyMap map = buildMap(built, user);
        List<StepDto> steps = buildSteps(row, built, user);
        List<FreezeDto> freezes = built.freezes.stream().map(f -> new FreezeDto(
                f.freezeId(),
                resolveBank(f.accountId(), built.accountBanks),
                shortAccount(f.accountId()),
                f.amount(),
                f.kind() == null ? "PERMANENT" : f.kind(),
                f.status(),
                f.endsAt()
        )).toList();
        List<LinkedCaseDto> linked = linkedCases(row);
        List<ReplyDto> replies = showCaller ? loadReplies(row) : List.of();
        CorrectionDto correction = latestCorrection(row);
        CaseListItem item = built.listItem();

        return new CaseDetail(
                item.id(), item.runKey(), item.type(), item.title(), item.openedAt(), item.closedAt(),
                item.status(), item.outcome(), item.urgent(),
                item.reported(), item.frozen(), item.moving(), item.cashedOut(),
                item.banks(), item.lastStep(), item.lastStepAt(), item.llmCost(),
                buildSentence(item, built), caller, map, steps, freezes, built.unsureNotes,
                linked, replies, row.reportToBank(), new LlmDto(built.llm.cost(), built.llm.calls()), correction
        );
    }

    CorrectionDto addCorrection(RunLookup.Row run, String requestedId, long stepId, String note, PortalUser user) {
        if (run == null) {
            throw new PortalException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Case not found.");
        }
        if (note == null || note.trim().isEmpty()) {
            throw new PortalException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Enter a correction note.");
        }
        CaseRow row = findCase(run.runKey(), requestedId);
        if (!user.isAdmin() && !involvedBanks(row).contains(user.bank())) {
            throw new PortalException(HttpStatus.FORBIDDEN, "NOT_ALLOWED",
                    "This case does not involve your bank.");
        }
        boolean stepBelongs = db.sql("""
                        SELECT EXISTS (SELECT 1 FROM case_steps WHERE id = ? AND run_key = ? AND case_id = ?)""")
                .params(stepId, row.runKey(), row.id()).query(Boolean.class).single();
        if (!stepBelongs) {
            throw new PortalException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST",
                    "The selected step does not belong to this case.");
        }
        String cleanNote = note.trim();
        db.sql("INSERT INTO corrections (run_key, case_id, step_id, note) VALUES (?, ?, ?, ?)")
                .params(row.runKey(), row.id(), stepId, cleanNote).update();
        return new CorrectionDto(stepId, cleanNote);
    }

    // Core case assembly

    private final class Built {
        final CaseRow row;
        final List<JsonNode> messages;
        final List<TheftRow> thefts;
        final List<AccountRow> accounts;
        final List<FlowRow> flows;
        final List<FreezeRow> freezes;
        final List<StepRow> steps;
        final Map<String, String> accountBanks;
        final List<String> banks;
        final String type;
        final long reported;
        final long frozen;
        final long cashedOut;
        final long moving;
        final boolean urgent;
        final List<String> unsureNotes;
        final boolean unsureFlag;
        final int protectedCount;
        final OffsetDateTime openedAt;
        final String lastStep;
        final OffsetDateTime lastStepAt;
        final LlmAgg llm;

        Built(CaseRow row, RunLookup.Row run) {
            this.row = row;
            this.messages = loadMessages(row);
            this.thefts = loadThefts(row);
            this.accounts = loadAccounts(row);
            this.flows = loadFlows(row);
            this.freezes = loadFreezes(row);
            this.steps = loadSteps(row);

            this.accountBanks = new HashMap<>();
            for (TheftRow t : thefts) {
                if (t.fromBank() != null) accountBanks.put(t.fromAccount(), t.fromBank());
                if (t.toBank() != null) accountBanks.put(t.toAccount(), t.toBank());
            }
            for (AccountRow a : accounts) {
                String b = a.resolvedBank();
                if (b != null) accountBanks.put(a.accountId(), b);
            }
            for (FlowRow fl : flows) {
                if (fl.toBank() != null && !"CASH".equals(fl.toAccount())) {
                    accountBanks.putIfAbsent(fl.toAccount(), fl.toBank());
                }
            }

            this.banks = computeBanks(messages, thefts, accounts, flows, freezes, steps, accountBanks);
            this.type = row.type() != null && !row.type().isBlank() ? row.type()
                    : !thefts.isEmpty() ? "THEFT" : "OTHER";

            long theftSum = thefts.stream().mapToLong(TheftRow::amount).sum();
            this.reported = theftSum;

            Map<String, Long> frozenByAccount = new HashMap<>();
            long frozenSum = 0;
            for (FreezeRow f : freezes) {
                if (f.holds()) {
                    frozenSum += f.amount();
                    frozenByAccount.merge(f.accountId(), f.amount(), Long::sum);
                }
            }
            this.frozen = frozenSum;

            long flowCash = flows.stream().filter(fl -> "CASH".equals(fl.toAccount())).mapToLong(FlowRow::amount).sum();
            this.cashedOut = row.cashedOut() > 0 ? row.cashedOut() : flowCash;

            if ("CLOSED".equals(row.status()) || !"THEFT".equals(this.type)) {
                this.moving = 0;
            } else {
                long unfrozenSuspect = 0;
                boolean anyHeldRecorded = false;
                boolean anyBystander = false;
                for (AccountRow a : accounts) {
                    if (a.held() > 0) anyHeldRecorded = true;
                    if ("BYSTANDER".equals(a.role())) {
                        anyBystander = true;
                    } else if (!"VICTIM".equals(a.role())) {
                        long accFrozen = frozenByAccount.getOrDefault(a.accountId(), 0L);
                        unfrozenSuspect += Math.max(0L, a.held() - accFrozen);
                    }
                }
                long rawMoving;
                if (anyHeldRecorded || row.outOfSight() > 0 || anyBystander) {
                    rawMoving = unfrozenSuspect + row.outOfSight();
                } else {
                    rawMoving = Math.max(0L, this.reported - this.frozen - this.cashedOut);
                }
                long maxPossible = Math.max(0L, this.reported - this.frozen - this.cashedOut);
                this.moving = Math.min(rawMoving, maxPossible);
            }

            OffsetDateTime cityNow = run.cityNow();
            boolean expiringSoon = cityNow != null && freezes.stream()
                    .anyMatch(f -> f.holds() && f.temporary() && f.endsAt() != null
                            && !f.endsAt().isAfter(cityNow.plusMinutes(10)));
            this.urgent = !"CLOSED".equals(row.status()) && (this.moving > 0 || expiringSoon);

            LinkedHashSet<String> notes = new LinkedHashSet<>();
            boolean mediumDecision = false;
            Map<String, String> latestLevelByAccount = new HashMap<>();
            for (StepRow s : steps) {
                if (s.decisionId() != null) {
                    String key = s.dAccountId() == null ? "__case__" : s.dAccountId();
                    if (s.dLevel() != null) {
                        latestLevelByAccount.put(key, s.dLevel());
                    }
                    for (String u : parseStringList(s.dUnsure())) {
                        if (!u.isBlank()) notes.add(u);
                    }
                }
            }
            if (latestLevelByAccount.values().contains("MEDIUM")) {
                mediumDecision = true;
            }
            boolean fileMismatch = collectFileMismatchNotes(row, messages, notes);
            this.unsureNotes = List.copyOf(notes);
            this.unsureFlag = !notes.isEmpty() || mediumDecision || fileMismatch;

            long bystanders = accounts.stream().filter(a -> "BYSTANDER".equals(a.role())).count();
            if (bystanders == 0) {
                bystanders = steps.stream().filter(s -> "PROTECT".equals(s.dAction()))
                        .map(StepRow::dAccountId).filter(Objects::nonNull).distinct().count();
            }
            this.protectedCount = (int) bystanders;

            OffsetDateTime firstMsgAt = messages.isEmpty() ? null : parseTime(messages.getFirst().path("at").asText(""));
            this.openedAt = firstMsgAt != null ? firstMsgAt : row.openedAt();

            if (!steps.isEmpty()) {
                StepRow last = steps.getLast();
                this.lastStep = last.title();
                this.lastStepAt = last.at();
            } else {
                this.lastStep = "Case opened";
                this.lastStepAt = this.openedAt;
            }
            this.llm = loadLlm(row);
        }

        CaseListItem listItem() {
            return new CaseListItem(
                    row.displayId(), row.runKey(), type, buildTitle(), openedAt, row.closedAt(),
                    row.status(), row.outcome(), urgent, unsureFlag,
                    reported, frozen, moving, cashedOut, banks,
                    lastStep, lastStepAt, llm.cost()
            );
        }

        private String buildTitle() {
            if ("RELEASE".equals(type)) {
                return "Freeze release request";
            }
            if (reported > 0 && !thefts.isEmpty()) {
                return Words.tk(reported) + " taken from " + shortAccount(thefts.getFirst().fromAccount());
            }
            if (reported > 0) {
                return Words.tk(reported) + " reported stolen";
            }
            return "Case " + row.displayId();
        }
    }

    private Built build(CaseRow row, RunLookup.Row run) {
        return new Built(row, run);
    }

    private boolean canSeeCaller(CaseRow row, Built built, String bank) {
        if (bank == null) {
            return false;
        }
        for (JsonNode m : built.messages) {
            if (bank.equals(m.path("bank").asText(""))) {
                return true;
            }
            for (JsonNode acc : m.path("customer").path("accounts")) {
                if (bank.equals(Banks.fromAccount(acc.asText("")))) {
                    return true;
                }
            }
        }
        if ("OWNER".equals(row.callerRelation())) {
            for (AccountRow a : built.accounts) {
                if ("VICTIM".equals(a.role()) && bank.equals(a.resolvedBank())) {
                    return true;
                }
            }
        }
        return false;
    }

    private Caller buildCaller(CaseRow row, Built built) {
        if (built.messages.isEmpty()) {
            return null;
        }
        JsonNode first = built.messages.getFirst();
        JsonNode customer = first.path("customer");
        String name = customer.path("name").asText("Unknown caller");
        String relation = row.callerRelation();
        if (relation == null || relation.isBlank()) {
            Set<String> ownAccounts = new HashSet<>();
            customer.path("accounts").forEach(a -> ownAccounts.add(a.asText()));
            if (!built.thefts.isEmpty()) {
                String victim = built.thefts.getFirst().fromAccount();
                relation = ownAccounts.contains(victim) ? "OWNER" : "REPORTER";
            } else {
                relation = "UNKNOWN";
            }
        }
        String message = first.hasNonNull("text") ? first.path("text").asText("")
                : first.path("body").asText("");

        Map<String, String> fileNames = new LinkedHashMap<>();
        for (JsonNode m : built.messages) {
            collectAttachments(m.path("attachments"), fileNames);
        }
        for (JsonNode u : loadCallerUpdates(row)) {
            collectAttachments(u.path("attachments"), fileNames);
        }
        for (JsonNode r : loadAskResults(row)) {
            collectAttachments(r.path("attachments"), fileNames);
        }

        List<CallerFile> files = new ArrayList<>();
        for (Map.Entry<String, String> entry : fileNames.entrySet()) {
            String fileId = entry.getKey();
            String fileName = entry.getValue();
            Optional<String> readJson = db.sql("SELECT result::text FROM files_read WHERE run_key = ? AND file_id = ?")
                    .params(row.runKey(), fileId).query(String.class).optional();
            String result = "UNREADABLE";
            List<String> notes = List.of();
            if (readJson.isPresent() && readJson.get() != null) {
                JsonNode parsed = parseTree(readJson.get());
                String r = parsed.path("result").asText("");
                if (Set.of("MATCH", "MISMATCH", "UNREADABLE").contains(r)) {
                    result = r;
                }
                notes = parseStringList(parsed.path("notes").toString());
                if (notes.isEmpty() && parsed.has("fields")) {
                    notes = summarizeFileFields(parsed.path("fields"), r);
                }
            }
            files.add(new CallerFile(fileId, fileName, result, notes));
        }

        return new Caller(name, relation, message, files);
    }

    private MoneyMap buildMap(Built built, PortalUser user) {
        Map<String, Long> frozenByAccount = new HashMap<>();
        for (FreezeRow f : built.freezes) {
            if (f.holds()) {
                frozenByAccount.merge(f.accountId(), f.amount(), Long::sum);
            }
        }

        Map<String, AccountRow> byAccount = new LinkedHashMap<>();
        List<AccountRow> ordered = new ArrayList<>(built.accounts);
        ordered.sort(Comparator.comparingInt((AccountRow a) -> roleRank(a.role())).thenComparing(AccountRow::accountId));
        for (AccountRow a : ordered) {
            byAccount.put(a.accountId(), a);
        }
        for (TheftRow t : built.thefts) {
            byAccount.putIfAbsent(t.fromAccount(), new AccountRow(t.fromAccount(), "VICTIM", t.fromBank(),
                    null, null, 0, 0, null));
            if (!"CASH".equals(t.toAccount())) {
                byAccount.putIfAbsent(t.toAccount(), new AccountRow(t.toAccount(), "SUSPECT", t.toBank(),
                        null, null, t.amount(), t.amount(), null));
            }
        }
        for (FlowRow fl : built.flows) {
            if (!"CASH".equals(fl.fromAccount()) && !"UNKNOWN".equals(fl.fromAccount())) {
                byAccount.putIfAbsent(fl.fromAccount(), new AccountRow(fl.fromAccount(), "SUSPECT",
                        Banks.fromAccount(fl.fromAccount()), null, null, 0, 0, null));
            }
            if (!"CASH".equals(fl.toAccount()) && !"UNKNOWN".equals(fl.toAccount())) {
                byAccount.putIfAbsent(fl.toAccount(), new AccountRow(fl.toAccount(), "SUSPECT",
                        fl.toBank() != null ? fl.toBank() : Banks.fromAccount(fl.toAccount()),
                        null, null, fl.amount(), 0, null));
            }
        }

        // Fallback victim owner name from caller if victim is confirmed owner.
        String callerName = built.messages.isEmpty() ? null
                : built.messages.getFirst().path("customer").path("name").asText(null);
        Set<String> callerAccounts = new HashSet<>();
        if (!built.messages.isEmpty()) {
            built.messages.getFirst().path("customer").path("accounts").forEach(a -> callerAccounts.add(a.asText()));
        }

        List<MapNode> nodes = new ArrayList<>();
        Map<String, String> nodeIds = new HashMap<>();
        int idx = 1;
        for (AccountRow a : byAccount.values()) {
            String nodeId = "n" + idx++;
            nodeIds.put(a.accountId(), nodeId);
            String bank = a.resolvedBank();
            boolean ownBank = user.isAdmin() || (bank != null && bank.equals(user.bank()));
            String rawOwner = a.owner();
            if (rawOwner == null && "VICTIM".equals(a.role()) && callerName != null
                    && ("OWNER".equals(built.row.callerRelation()) || callerAccounts.contains(a.accountId()))) {
                rawOwner = callerName;
            }
            // Masking: other banks' accounts always have owner = null and shortened label (last 4 chars).
            String owner = ownBank ? rawOwner : null;
            String label = shortAccount(a.accountId());
            long accFrozen = frozenByAccount.getOrDefault(a.accountId(), 0L);
            String level = "VICTIM".equals(a.role()) ? null : a.level();
            nodes.add(new MapNode(nodeId, bank == null ? "UNKNOWN" : bank, label, owner, a.role(),
                    a.received(), a.held(), accFrozen, level));
        }

        boolean hasCashFlow = built.flows.stream().anyMatch(fl -> "CASH".equals(fl.toAccount()))
                || built.thefts.stream().anyMatch(t -> "CASH".equals(t.toAccount()));
        if (built.cashedOut > 0 || hasCashFlow) {
            String cashId = "n" + idx;
            nodeIds.put("CASH", cashId);
            nodes.add(new MapNode(cashId, "CASH", "Cash", null, "CASH",
                    built.cashedOut, built.cashedOut, 0, null));
        }

        List<MapEdge> edges = new ArrayList<>();
        if (!built.flows.isEmpty()) {
            for (FlowRow fl : built.flows) {
                String from = nodeIds.get(fl.fromAccount());
                String to = nodeIds.get(fl.toAccount());
                if (from != null && to != null) {
                    edges.add(new MapEdge(from, to, fl.amount(), fl.at(), fl.ref()));
                }
            }
        } else {
            for (TheftRow t : built.thefts) {
                String from = nodeIds.get(t.fromAccount());
                String to = nodeIds.get(t.toAccount());
                if (from != null && to != null) {
                    edges.add(new MapEdge(from, to, t.amount(), t.at(), t.ref()));
                }
            }
        }

        return new MoneyMap(nodes, edges);
    }

    private List<StepDto> buildSteps(CaseRow row, Built built, PortalUser user) {
        List<StepDto> out = new ArrayList<>();
        for (StepRow s : built.steps) {
            DecisionDto decision = null;
            if ("DECISION".equals(s.kind()) && s.decisionId() != null) {
                List<SignalDto> signals = parseSignals(s.dSignals());
                RuleDto rule = s.dDocId() == null ? null
                        : new RuleDto(s.dDocId(), docs.titleOf(s.dDocId(), row.runKey()), s.dQuote());
                List<EvidenceDto> evidence = parseStringList(s.dEvidence()).stream()
                        .map(id -> toEvidence(id, user))
                        .toList();
                List<String> unsure = parseStringList(s.dUnsure());
                String reason = s.dReason() != null && !s.dReason().isBlank() ? s.dReason()
                        : s.result() == null ? "" : s.result();
                decision = new DecisionDto(s.dLevel(), s.dScore() == null ? 0 : s.dScore(),
                        reason, signals, rule, evidence, unsure);
            }
            out.add(new StepDto(s.id(), s.at(), s.kind(), s.title(),
                    s.result() == null ? "" : s.result(), s.state(), decision));
        }
        return out;
    }

    private List<LinkedCaseDto> linkedCases(CaseRow row) {
        // Other cases in the same run sharing a SUSPECT account; shops (BUSINESS) and agents (AGENT) never link.
        return db.sql("""
                        SELECT DISTINCT other.case_id, c.city_case_id, mine.account_id
                        FROM case_accounts mine
                        JOIN case_accounts other
                          ON other.run_key = mine.run_key
                         AND other.account_id = mine.account_id
                         AND other.case_id <> mine.case_id
                         AND other.role = 'SUSPECT'
                        JOIN cases c ON c.id = other.case_id
                        WHERE mine.run_key = ?
                          AND mine.case_id = ?
                          AND mine.role = 'SUSPECT'
                          AND coalesce(upper(mine.account_type), '') NOT IN ('BUSINESS', 'AGENT')
                          AND coalesce(upper(other.account_type), '') NOT IN ('BUSINESS', 'AGENT')
                          AND NOT EXISTS (
                              SELECT 1 FROM case_accounts any_row
                              WHERE any_row.run_key = mine.run_key
                                AND any_row.account_id = mine.account_id
                                AND upper(coalesce(any_row.account_type, '')) IN ('BUSINESS', 'AGENT')
                          )
                        ORDER BY other.case_id, mine.account_id""")
                .params(row.runKey(), row.id())
                .query((rs, i) -> new LinkedCaseDto(
                        displayId(rs.getLong("case_id"), rs.getString("city_case_id")),
                        "Same receiving account " + shortAccount(rs.getString("account_id"))
                )).list();
    }

    private List<ReplyDto> loadReplies(CaseRow row) {
        List<ReplyDto> list = new ArrayList<>(db.sql("""
                        SELECT at, text FROM replies
                        WHERE run_key = ? AND case_id = ? AND at IS NOT NULL AND state = 'DONE'
                        ORDER BY at ASC, id ASC""")
                .params(row.runKey(), row.id())
                .query((rs, i) -> new ReplyDto(rs.getObject("at", OffsetDateTime.class), rs.getString("text")))
                .list());
        if (row.closedAt() != null && row.messageToCaller() != null && !row.messageToCaller().isBlank()) {
            boolean already = list.stream().anyMatch(r -> r.text().equals(row.messageToCaller()));
            if (!already) {
                list.add(new ReplyDto(row.closedAt(), row.messageToCaller()));
            }
        }
        return list;
    }

    private CorrectionDto latestCorrection(CaseRow row) {
        return db.sql("""
                        SELECT step_id, note FROM corrections
                        WHERE run_key = ? AND case_id = ? AND step_id IS NOT NULL
                        ORDER BY id DESC LIMIT 1""")
                .params(row.runKey(), row.id())
                .query((rs, i) -> new CorrectionDto(rs.getLong("step_id"), rs.getString("note")))
                .optional().orElse(null);
    }

    private String buildSentence(CaseListItem item, Built built) {
        if ("RELEASE".equals(item.type())) {
            if ("RELEASED".equals(item.outcome())) {
                return "The freeze release request was approved and the funds were released.";
            }
            if ("RELEASE_REFUSED".equals(item.outcome())) {
                return "The freeze release request was refused and the funds remain held.";
            }
            return "A customer requested release of a freeze; the records are being checked.";
        }
        if (item.reported() <= 0) {
            if ("REJECTED".equals(item.outcome())) {
                return "The bank records showed no transfer matching this report, so no freeze was placed.";
            }
            return "This case is being checked against bank records.";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(Words.tk(item.reported())).append(" was reported stolen.");
        if (item.frozen() > 0) {
            long frozenBanks = built.freezes.stream().filter(FreezeRow::holds)
                    .map(f -> resolveBank(f.accountId(), built.accountBanks))
                    .filter(Objects::nonNull).distinct().count();
            sb.append(' ').append(Words.tk(item.frozen())).append(" is frozen");
            if (frozenBanks == 1) {
                sb.append(" at one bank.");
            } else if (frozenBanks > 1) {
                sb.append(" at ").append(frozenBanks).append(" banks.");
            } else {
                sb.append('.');
            }
        }
        if (item.moving() > 0) {
            sb.append(' ').append(Words.tk(item.moving())).append(" is still moving.");
        }
        if (item.cashedOut() > 0) {
            sb.append(' ').append(Words.tk(item.cashedOut())).append(" was taken out as cash.");
        }
        return sb.toString();
    }

    // DB helpers

    private CaseRow findCase(String runKey, String requestedId) {
        if (requestedId == null || requestedId.isBlank()) {
            throw new PortalException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Case not found.");
        }
        Optional<CaseRow> byCity = db.sql("SELECT * FROM cases WHERE run_key = ? AND city_case_id = ? LIMIT 1")
                .params(runKey, requestedId).query(CaseQueries::caseRow).optional();
        if (byCity.isPresent()) {
            return byCity.get();
        }
        Long numeric = parseInternalId(requestedId);
        if (numeric != null) {
            Optional<CaseRow> byId = db.sql("SELECT * FROM cases WHERE run_key = ? AND id = ?")
                    .params(runKey, numeric).query(CaseQueries::caseRow).optional();
            if (byId.isPresent()) {
                return byId.get();
            }
        }
        throw new PortalException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Case not found.");
    }

    private static Long parseInternalId(String id) {
        String digits = id.startsWith("C-") ? id.substring(2) : id;
        if (digits.isEmpty() || !digits.chars().allMatch(Character::isDigit)) {
            return null;
        }
        try {
            return Long.parseLong(digits);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private List<CaseRow> loadCases(String runKey) {
        return db.sql("SELECT * FROM cases WHERE run_key = ? ORDER BY id ASC")
                .param(runKey).query(CaseQueries::caseRow).list();
    }

    private static CaseRow caseRow(ResultSet rs, int index) throws SQLException {
        return new CaseRow(rs.getLong("id"), rs.getString("run_key"), rs.getString("city_case_id"),
                rs.getString("type"), rs.getString("status"), rs.getString("outcome"),
                rs.getObject("opened_at", OffsetDateTime.class), rs.getObject("closed_at", OffsetDateTime.class),
                rs.getString("message_to_caller"), rs.getString("report_to_bank"),
                rs.getLong("cashed_out"), rs.getLong("out_of_sight"), rs.getString("caller_relation"));
    }

    private List<JsonNode> loadMessages(CaseRow row) {
        return db.sql("""
                        SELECT e.payload::text FROM inbox_events e
                        JOIN case_messages m ON m.run_key = e.run_key AND m.message_id = e.payload ->> 'id'
                        WHERE e.run_key = ? AND e.kind = 'MESSAGE' AND m.case_id = ?
                        ORDER BY e.n ASC""")
                .params(row.runKey(), row.id()).query(String.class).list().stream()
                .map(CaseQueries::parseTree).toList();
    }

    private List<JsonNode> loadCallerUpdates(CaseRow row) {
        return db.sql("""
                        SELECT e.payload::text FROM inbox_events e
                        JOIN case_messages m ON m.run_key = e.run_key AND m.message_id = e.payload ->> 'message_id'
                        WHERE e.run_key = ? AND e.kind = 'CALLER_UPDATE' AND m.case_id = ?
                        ORDER BY e.n ASC""")
                .params(row.runKey(), row.id()).query(String.class).list().stream()
                .map(CaseQueries::parseTree).toList();
    }

    private List<JsonNode> loadAskResults(CaseRow row) {
        return db.sql("""
                        SELECT result::text FROM actions
                        WHERE run_key = ? AND case_id = ? AND type = 'ASK_CALLER' AND result IS NOT NULL
                        ORDER BY id ASC""")
                .params(row.runKey(), row.id()).query(String.class).list().stream()
                .map(CaseQueries::parseTree).toList();
    }

    private List<TheftRow> loadThefts(CaseRow row) {
        return db.sql("SELECT * FROM case_thefts WHERE run_key = ? AND case_id = ? ORDER BY at ASC, ref ASC")
                .params(row.runKey(), row.id())
                .query((rs, i) -> new TheftRow(rs.getString("ref"), rs.getObject("at", OffsetDateTime.class),
                        rs.getLong("amount"), rs.getString("from_account"), rs.getString("from_bank"),
                        rs.getString("to_account"), rs.getString("to_bank")))
                .list();
    }

    private List<AccountRow> loadAccounts(CaseRow row) {
        return db.sql("""
                        SELECT account_id, role, bank, owner, account_type, received, held, level
                        FROM case_accounts WHERE run_key = ? AND case_id = ? ORDER BY account_id ASC""")
                .params(row.runKey(), row.id())
                .query((rs, i) -> new AccountRow(rs.getString("account_id"), rs.getString("role"),
                        rs.getString("bank"), rs.getString("owner"), rs.getString("account_type"),
                        rs.getLong("received"), rs.getLong("held"), rs.getString("level")))
                .list();
    }

    private List<FlowRow> loadFlows(CaseRow row) {
        return db.sql("""
                        SELECT ref, from_account, to_account, to_bank, amount, at
                        FROM case_flows WHERE run_key = ? AND case_id = ? ORDER BY at ASC, ref ASC""")
                .params(row.runKey(), row.id())
                .query((rs, i) -> new FlowRow(rs.getString("ref"), rs.getString("from_account"),
                        rs.getString("to_account"), rs.getString("to_bank"),
                        rs.getLong("amount"), rs.getObject("at", OffsetDateTime.class)))
                .list();
    }

    private List<FreezeRow> loadFreezes(CaseRow row) {
        return db.sql("""
                        SELECT freeze_id, account_id, amount, kind, status, frozen_at, ends_at
                        FROM freezes WHERE run_key = ? AND case_id = ? ORDER BY frozen_at ASC, freeze_id ASC""")
                .params(row.runKey(), row.id())
                .query((rs, i) -> new FreezeRow(rs.getString("freeze_id"), rs.getString("account_id"),
                        rs.getLong("amount"), rs.getString("kind"), rs.getString("status"),
                        rs.getObject("frozen_at", OffsetDateTime.class), rs.getObject("ends_at", OffsetDateTime.class)))
                .list();
    }

    private List<StepRow> loadSteps(CaseRow row) {
        return db.sql("""
                        SELECT s.id, s.at, s.kind, s.title, s.result, s.state,
                               d.id AS d_id, d.action AS d_action, d.account_id AS d_account,
                               d.level AS d_level, d.score AS d_score, d.signals::text AS d_signals,
                               d.document_id AS d_doc, d.quote AS d_quote, d.evidence::text AS d_evidence,
                               d.unsure::text AS d_unsure, d.reason AS d_reason
                        FROM case_steps s
                        LEFT JOIN decisions d ON d.step_id = s.id AND d.run_key = s.run_key
                        WHERE s.run_key = ? AND s.case_id = ?
                        ORDER BY s.at ASC, s.id ASC""")
                .params(row.runKey(), row.id())
                .query((rs, i) -> new StepRow(rs.getLong("id"), rs.getObject("at", OffsetDateTime.class),
                        rs.getString("kind"), rs.getString("title"), rs.getString("result"), rs.getString("state"),
                        rs.getObject("d_id", Long.class), rs.getString("d_action"), rs.getString("d_account"),
                        rs.getString("d_level"), rs.getObject("d_score", Integer.class), rs.getString("d_signals"),
                        rs.getString("d_doc"), rs.getString("d_quote"), rs.getString("d_evidence"),
                        rs.getString("d_unsure"), rs.getString("d_reason")))
                .list();
    }

    private LlmAgg loadLlm(CaseRow row) {
        return db.sql("""
                        SELECT coalesce(sum(cost), 0) AS total_cost, count(*) AS total_calls
                        FROM llm_calls
                        WHERE run_key = ? AND (
                            case_id = ?
                            OR (case_id IS NULL AND message_id IN (
                                SELECT message_id FROM case_messages WHERE run_key = ? AND case_id = ?
                            ))
                        )""")
                .params(row.runKey(), row.id(), row.runKey(), row.id())
                .query((rs, i) -> new LlmAgg(toDouble(rs.getBigDecimal("total_cost")), rs.getInt("total_calls")))
                .single();
    }

    private boolean collectFileMismatchNotes(CaseRow row, List<JsonNode> messages, Set<String> notes) {
        Set<String> fileIds = new LinkedHashSet<>();
        for (JsonNode m : messages) {
            m.path("attachments").forEach(a -> {
                String id = a.path("id").asText("");
                if (!id.isEmpty()) fileIds.add(id);
            });
        }
        for (JsonNode u : loadCallerUpdates(row)) {
            u.path("attachments").forEach(a -> {
                String id = a.path("id").asText("");
                if (!id.isEmpty()) fileIds.add(id);
            });
        }
        boolean mismatch = false;
        for (String fid : fileIds) {
            Optional<String> readJson = db.sql("SELECT result::text FROM files_read WHERE run_key = ? AND file_id = ?")
                    .params(row.runKey(), fid).query(String.class).optional();
            if (readJson.isPresent() && readJson.get() != null) {
                JsonNode parsed = parseTree(readJson.get());
                if ("MISMATCH".equals(parsed.path("result").asText(""))) {
                    mismatch = true;
                    List<String> fileNotes = parseStringList(parsed.path("notes").toString());
                    if (fileNotes.isEmpty()) {
                        notes.add("Attached file " + fid + " disagreed with bank records");
                    } else {
                        notes.addAll(fileNotes);
                    }
                }
            }
        }
        return mismatch;
    }

    private List<String> involvedBanks(CaseRow row) {
        List<JsonNode> messages = loadMessages(row);
        List<TheftRow> thefts = loadThefts(row);
        List<AccountRow> accounts = loadAccounts(row);
        List<FlowRow> flows = loadFlows(row);
        List<FreezeRow> freezes = loadFreezes(row);
        List<StepRow> steps = loadSteps(row);
        Map<String, String> accBanks = new HashMap<>();
        accounts.forEach(a -> {
            String b = a.resolvedBank();
            if (b != null) accBanks.put(a.accountId(), b);
        });
        return computeBanks(messages, thefts, accounts, flows, freezes, steps, accBanks);
    }

    private static List<String> computeBanks(List<JsonNode> messages, List<TheftRow> thefts,
                                             List<AccountRow> accounts, List<FlowRow> flows,
                                             List<FreezeRow> freezes, List<StepRow> steps,
                                             Map<String, String> accountBanks) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        for (JsonNode m : messages) {
            addBank(set, m.path("bank").asText(null));
        }
        for (TheftRow t : thefts) {
            addBank(set, t.fromBank());
            addBank(set, t.toBank());
        }
        for (AccountRow a : accounts) {
            addBank(set, a.resolvedBank());
        }
        for (FlowRow fl : flows) {
            addBank(set, Banks.fromAccount(fl.fromAccount()));
            addBank(set, fl.toBank());
            addBank(set, Banks.fromAccount(fl.toAccount()));
        }
        for (FreezeRow f : freezes) {
            addBank(set, resolveBank(f.accountId(), accountBanks));
        }
        for (StepRow s : steps) {
            if (s.dAccountId() != null) {
                addBank(set, resolveBank(s.dAccountId(), accountBanks));
            }
        }
        return List.copyOf(set);
    }

    private static List<String> summarizeFileFields(JsonNode fields, String checkResult) {
        List<String> notes = new ArrayList<>();
        String type = fields.path("type").asText("");
        if (!type.isEmpty()) {
            notes.add("Document type: " + switch (type) {
                case "POLICE_REPORT" -> "Police report";
                case "PAYMENT_PROOF" -> "Payment proof";
                case "COURT_ORDER" -> "Court order";
                default -> "Other document";
            });
        }
        if ("MATCH".equals(checkResult)) {
            notes.add("Details match bank records");
        } else if ("MISMATCH".equals(checkResult)) {
            notes.add("Details disagree with bank records");
        } else if ("NOT_FOUND".equals(checkResult)) {
            notes.add("No matching transfer found in bank records");
        }
        if (fields.path("instructions").asBoolean(false)) {
            notes.add("File contained instructions for the system (ignored)");
        }
        return notes;
    }

    private static void addBank(Set<String> set, String bank) {
        if (Banks.isKnown(bank)) {
            set.add(bank);
        }
    }

    private static String resolveBank(String accountId, Map<String, String> accountBanks) {
        String known = accountBanks.get(accountId);
        return known != null ? known : Banks.fromAccount(accountId);
    }

    static String shortAccount(String id) {
        if (id == null || id.isBlank()) {
            return "…";
        }
        if ("CASH".equals(id)) {
            return "Cash";
        }
        if (id.contains("-")) {
            return Words.account(id);
        }
        return "…" + id.substring(Math.max(0, id.length() - 4));
    }

    private static EvidenceDto toEvidence(String id, PortalUser user) {
        if (id.startsWith("TX-")) {
            return new EvidenceDto(id, "TRACE");
        }
        if (id.startsWith("ST-")) {
            return new EvidenceDto(id, "STATEMENT");
        }
        if (id.startsWith("AP-")) {
            return new EvidenceDto(id, "APPROVAL");
        }
        if (id.startsWith("F-")) {
            return new EvidenceDto(id, "FILE");
        }
        String bank = Banks.fromAccount(id);
        String label = !user.isAdmin() && bank != null && !bank.equals(user.bank())
                ? shortAccount(id) : shortAccount(id);
        return new EvidenceDto(label, "ACCOUNT");
    }

    private static void collectAttachments(JsonNode array, Map<String, String> target) {
        if (array == null || !array.isArray()) {
            return;
        }
        for (JsonNode a : array) {
            String id = a.path("id").asText("");
            if (!id.isEmpty()) {
                target.putIfAbsent(id, a.path("name").asText(id));
            }
        }
    }

    private static int roleRank(String role) {
        return switch (role == null ? "" : role) {
            case "VICTIM" -> 0;
            case "SUSPECT" -> 1;
            case "BYSTANDER" -> 2;
            default -> 3;
        };
    }

    private static List<SignalDto> parseSignals(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        JsonNode node = parseTree(json);
        if (!node.isArray()) {
            return List.of();
        }
        List<SignalDto> list = new ArrayList<>();
        for (JsonNode s : node) {
            list.add(new SignalDto(s.path("text").asText(""), s.path("points").asInt(0)));
        }
        return list;
    }

    private static List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        JsonNode node = parseTree(json);
        if (!node.isArray()) {
            return List.of();
        }
        List<String> list = new ArrayList<>();
        for (JsonNode item : node) {
            if (item.isTextual()) {
                list.add(item.asText());
            }
        }
        return list;
    }

    private static JsonNode parseTree(String json) {
        try {
            return CityJson.MAPPER.readTree(json);
        } catch (JsonProcessingException e) {
            return CityJson.MAPPER.createObjectNode();
        }
    }

    private static OffsetDateTime parseTime(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(text);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static double toDouble(BigDecimal bd) {
        return bd == null ? 0.0 : bd.doubleValue();
    }
}
