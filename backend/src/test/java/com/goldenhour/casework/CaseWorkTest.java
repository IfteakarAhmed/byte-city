package com.goldenhour.casework;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.goldenhour.TestCity;
import com.goldenhour.TestRules;
import com.goldenhour.city.ActionType;
import com.goldenhour.city.CityJson;
import com.goldenhour.city.NewAction;
import com.goldenhour.decide.Ask;
import com.goldenhour.decide.Decision;
import com.goldenhour.decide.FreezeState;
import com.goldenhour.decide.TheftCase;
import com.goldenhour.decide.TheftDecider;
import com.goldenhour.engine.Action;
import com.goldenhour.engine.CaseRef;
import com.goldenhour.engine.Intent;
import com.goldenhour.engine.Plan;
import com.goldenhour.rules.EvidenceKind;
import com.goldenhour.rules.RuleBook;
import com.goldenhour.rules.RuleChange;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What a case still needs, from facts alone. All data is invented. */
class CaseWorkTest {
    private static final WorkProperties WORK = new WorkProperties(6, 3, 2, 5, 2, 7, 4, 1, 30);

    private final TestCity city = new TestCity();
    private final List<Action> actions = new ArrayList<>();
    private final List<OwnFreeze> freezes = new ArrayList<>();
    private RuleBook book = TestRules.book();
    private Long duplicateOf;
    private OffsetDateTime endsAt = TestCity.minute(65);

    // The first second

    @Test
    void everythingThatTakesTimeStartsInTheFirstSecond() {
        newAccount("BC-5001");
        city.story(com.goldenhour.decide.Story.Kind.THEFT, null);
        city.steal(0, "BC-5001", 150_000);

        List<String> keys = keys(plan());

        assertEquals(Set.of("ASK:HOW_IT_HAPPENED", "ASK:POLICE_REPORT", "ESCALATE:BC-5001:1", "WATCH:BC-5001:1"),
                Set.copyOf(keys));
    }

    @Test
    void aSmallLossNeedsNoPoliceReport() {
        newAccount("NB-5001");
        city.steal(0, "NB-5001", 25_000);

        assertFalse(keys(plan()).contains("ASK:POLICE_REPORT"));
    }

    @Test
    void askingAgainWithNothingNewAddsNothing() {
        newAccount("NB-5001");
        city.steal(0, "NB-5001", 20_000);
        List<Intent> first = plan();
        first.forEach(i -> sent(i, Action.State.SENT, null, null));
        pending("NB-5001", 20_000);

        assertEquals(List.of(), plan());
    }

    // Freezing

    @Test
    void aFreezeCarriesRuleAndEvidence() {
        newAccount("NB-5001");
        String ref = city.steal(0, "NB-5001", 20_000);
        city.statement();

        JsonNode request = only(plan(), "FREEZE:NB-5001:1");

        assertEquals("NB-M03", request.path("basis").asText());
        assertEquals(20_000, request.path("amount").asLong());
        assertEquals(List.of(ref, "NB-5001", "ST-1"), ids(request));
        assertFalse(request.has("channel"));
    }

    /** Opened years ago, used twice long ago, then silent: a sold account looks like this. */
    @Test
    void anOldAccountThatWasHardlyUsedIsFrozenWhileTheMoneyIsStillThere() {
        city.account("NB-5001", "STUDENT", 300);
        city.hardlyUsed("NB-5001", 5);
        city.steal(0, "NB-5001", 18_000);

        assertTrue(has(plan(), "FREEZE:NB-5001:1"));
    }

    @Test
    void doelIsSplit() {
        newAccount("DW-5001");
        city.steal(0, "DW-5001", 120_000);

        List<Long> amounts = plan().stream().filter(i -> i.key().startsWith("FREEZE:"))
                .map(i -> json(i.action()).path("amount").asLong()).toList();

        assertEquals(List.of(50_000L, 50_000L, 20_000L), amounts);
    }

    @Test
    void skylineWaitsForTheStatement() {
        newAccount("SK-5001");
        city.unconnected("SKY");
        city.steal(0, "SK-5001", 20_000);

        assertFalse(has(plan(), "FREEZE:"));
        city.statement();
        assertTrue(has(plan(), "FREEZE:"));
    }

    @Test
    void byteCityWaitsForTheApprovalAndThenSendsIt() {
        newAccount("BC-5001");
        city.steal(0, "BC-5001", 150_000);
        assertFalse(has(plan(), "FREEZE:"));

        city.holding("AP-1", EvidenceKind.APPROVAL, "BC-5001", 150_000L);

        assertTrue(ids(only(plan(), "FREEZE:BC-5001:1")).contains("AP-1"));
    }

    @Test
    void withoutApprovalByteCityFreezesUpToItsOwnLimit() {
        newAccount("BC-5001");
        city.steal(0, "BC-5001", 150_000);
        sent("ESCALATE:BC-5001:1", new NewAction.Escalate("BC-5001", 150_000, List.of()), Action.State.REJECTED,
                null, null);

        assertEquals(100_000, only(plan(), "FREEZE:BC-5001:1").path("amount").asLong());
    }

    @ParameterizedTest
    @CsvSource({"80,false", "91,true"})
    void theNightDeskIsUsedFromHalfPastEleven(int minute, boolean night) {
        newAccount("OH-5001");
        city.steal(0, "OH-5001", 30_000);
        city.now(minute);
        endsAt = TestCity.minute(200);

        assertEquals(night ? "NIGHT" : "", only(plan(), "FREEZE:OH-5001:1").path("channel").asText(""));
    }

    @Test
    void noFreezeThatCannotBeReadyInTime() {
        newAccount("NB-5001");
        city.steal(0, "NB-5001", 20_000);
        city.now(58);

        assertFalse(has(plan(), "FREEZE:"));
    }

    // Refusals

    @Test
    void theOtherDeskIsTriedAfterAWrongChannel() {
        newAccount("OH-5001");
        String ref = city.steal(0, "OH-5001", 30_000);
        refused("OH-5001", 30_000, "OH-M05", List.of(ref, "OH-5001"), null, "WRONG_CHANNEL");

        assertEquals("NIGHT", only(plan(), "FREEZE:OH-5001:2").path("channel").asText());
    }

    @Test
    void missingEvidenceIsSentOnceWeHaveIt() {
        newAccount("NB-5001");
        String ref = city.steal(0, "NB-5001", 20_000);
        refused("NB-5001", 20_000, "NB-M03", List.of(ref, "NB-5001"), null, "EVIDENCE_MISSING");
        assertFalse(has(plan(), "FREEZE:"));

        city.statement();

        assertTrue(has(plan(), "FREEZE:NB-5001:2"));
    }

    @Test
    void aPoliceReportIsAskedForWhenTheBankWantsIt() {
        newAccount("NB-5001");
        String ref = city.steal(0, "NB-5001", 20_000);
        refused("NB-5001", 20_000, "NB-M03", List.of(ref, "NB-5001"), null, "POLICE_REPORT_REQUIRED");

        List<Intent> plan = plan();

        assertTrue(has(plan, "ASK:POLICE_REPORT"));
        assertFalse(has(plan, "FREEZE:"));
    }

    @Test
    void overTheLimitAsksForAnApprovalThenTriesAgain() {
        newAccount("BC-5001");
        String ref = city.steal(0, "BC-5001", 90_000);
        refused("BC-5001", 90_000, "BC-M04", List.of(ref, "BC-5001"), null, "OVER_LIMIT");
        List<Intent> first = plan();
        assertTrue(has(first, "ESCALATE:BC-5001:1"));
        assertFalse(has(first, "FREEZE:"));

        city.holding("AP-1", EvidenceKind.APPROVAL, "BC-5001", 90_000L);

        assertTrue(has(plan(), "FREEZE:BC-5001:2"));
    }

    @Test
    void afterTooLittleBalanceOnlyASmallerAmountIsSent() {
        newAccount("NB-5001");
        String ref = city.steal(0, "NB-5001", 20_000);
        refused("NB-5001", 20_000, "NB-M03", List.of(ref, "NB-5001"), null, "INSUFFICIENT_BALANCE");
        assertFalse(has(plan(), "FREEZE:"));

        city.pay(20, "NB-5001", "CASH", 5_000);

        assertEquals(15_000, only(plan(), "FREEZE:NB-5001:2").path("amount").asLong());
    }

    @Test
    void aDuplicateIsNeverSentAgain() {
        newAccount("NB-5001");
        String ref = city.steal(0, "NB-5001", 20_000);
        refused("NB-5001", 20_000, "NB-M03", List.of(ref, "NB-5001"), null, "DUPLICATE_REQUEST");
        city.statement();

        assertFalse(has(plan(), "FREEZE:"));
    }

    @Test
    void anInvalidBasisIsTriedAgainOnlyUnderAnotherDocument() {
        newAccount("NB-5001");
        String ref = city.steal(0, "NB-5001", 20_000);
        refused("NB-5001", 20_000, "NB-M03", List.of(ref, "NB-5001"), null, "BASIS_INVALID");
        assertFalse(has(plan(), "FREEZE:"));

        replace("NB-M03", "NB-X90", "NEON");

        assertEquals("NB-X90", only(plan(), "FREEZE:NB-5001:2").path("basis").asText());
    }

    // Temporary freezes at Neon

    @Test
    void aLargeNeonFreezeIsRenewedBeforeItEnds() {
        temporaryNeonFreeze(10, 40);
        city.now(32);
        assertFalse(has(plan(), "RENEW:"));

        city.now(33);

        JsonNode request = only(plan(), "RENEW:FZ-1:1");
        assertEquals("NB-C14", request.path("basis").asText());
        assertEquals(60_000, request.path("amount").asLong());
    }

    @Test
    void aRenewalOnItsWayIsNotRepeated() {
        temporaryNeonFreeze(10, 40);
        city.now(34);
        plan().stream().filter(i -> i.key().startsWith("RENEW:")).forEach(i -> sent(i, Action.State.SENT, null, null));

        assertFalse(has(plan(), "RENEW:"));
        assertFalse(has(plan(), "FREEZE:"));
    }

    @Test
    void aMatchingPoliceReportConfirmsAtOnce() {
        temporaryNeonFreeze(10, 40);
        city.holding("F-1", EvidenceKind.POLICE_REPORT, null, null);
        city.now(20);

        JsonNode request = only(plan(), "CONFIRM:FZ-1:1");

        assertEquals("NB-C14", request.path("basis").asText());
        assertTrue(ids(request).contains("F-1"));
        assertFalse(has(plan(), "RENEW:"));
    }

    /** Medium, frozen on a sign in its own records: the renewal is judged by the same rule as the freeze. */
    @Test
    void aTemporaryFreezeOnAMediumAccountIsRenewed() {
        city.account("NB-5001", "PERSONAL", 5_000, 15_000, 16_000, 14_000);
        city.statement();
        String ref = city.steal(0, "NB-5001", 60_000);
        assertEquals(60_000, only(plan(), "FREEZE:NB-5001:1").path("amount").asLong());
        own(new FreezeState("FZ-1", "NB-5001", 60_000, FreezeState.Status.ACTIVE, true, "NB-C14", true, Set.of(ref),
                TestCity.minute(10), null), "NEON", 40);
        city.now(34);

        assertTrue(has(plan(), "RENEW:FZ-1:1"));
        assertFalse(has(plan(), "RELEASE:"));
    }

    @Test
    void aTemporaryFreezeWeNoLongerTrustIsLetGo() {
        city.account("NB-5001", "PERSONAL", 5_000, 30_000, 32_000, 31_000);
        city.story(com.goldenhour.decide.Story.Kind.THEFT, null);
        city.statement();
        String ref = city.steal(0, "NB-5001", 60_000);
        own(new FreezeState("FZ-1", "NB-5001", 60_000, FreezeState.Status.ACTIVE, true, "NB-C14", true, Set.of(ref),
                TestCity.minute(10), null), "NEON", 40);
        city.now(34);

        List<Intent> plan = plan();

        assertTrue(has(plan, "RELEASE:FZ-1:1"));
        assertFalse(has(plan, "RENEW:"));
    }

    @Test
    void aLapsedFreezeIsAskedForAgain() {
        newAccount("NB-5001");
        city.statement();
        String ref = city.steal(0, "NB-5001", 60_000);
        own(new FreezeState("FZ-1", "NB-5001", 60_000, FreezeState.Status.LAPSED, true, "NB-C14", true, Set.of(ref),
                TestCity.minute(5), TestCity.minute(35)), "NEON", 35);
        city.now(36);

        assertTrue(has(plan(), "FREEZE:NB-5001:"));
    }

    // Rule changes

    @Test
    void aPermanentFreezeUnderReviewIsConfirmedUnderTheNewRule() {
        newAccount("OH-5001");
        String ref = city.steal(0, "OH-5001", 30_000);
        own(new FreezeState("FZ-1", "OH-5001", 30_000, FreezeState.Status.UNDER_REVIEW, false, "OH-M05", true,
                Set.of(ref), TestCity.minute(10), null), "OHB", null);
        replace("OH-M05", "OH-X90", "OHB");
        city.now(20);

        JsonNode request = only(plan(), "CONFIRM:FZ-1:1");

        assertEquals("OH-X90", request.path("basis").asText());
        assertEquals(List.of(ref, "OH-5001"), ids(request));
    }

    @Test
    void aRuleFromAnotherBodyConfirmsNothing() {
        newAccount("OH-5001");
        String ref = city.steal(0, "OH-5001", 30_000);
        own(new FreezeState("FZ-1", "OH-5001", 30_000, FreezeState.Status.UNDER_REVIEW, false, "OH-M05", true,
                Set.of(ref), TestCity.minute(10), null), "OHB", null);
        replace("OH-M05", "ZZ-X90", "Some Other Council");
        city.now(20);

        assertFalse(has(plan(), "CONFIRM:"));
    }

    // Closing

    @Test
    void aCaseWithAFreezeStaysOpenUntilTheEnd() {
        permanentFreeze(20_000);
        city.now(40);
        assertEquals(Optional.empty(), close());

        city.now(61);

        assertEquals(Optional.of(Closer.Result.RECOVERED), close());
    }

    @Test
    void moneyThatIsGoneClosesAtOnce() {
        newAccount("NB-5001");
        city.steal(0, "NB-5001", 20_000);
        city.pay(3, "NB-5001", "CASH", 20_000);

        assertEquals(Optional.of(Closer.Result.LOST), close());
    }

    @Test
    void partOfTheMoneyIsPartial() {
        newAccount("NB-5001");
        String ref = city.steal(0, "NB-5001", 20_000);
        city.pay(3, "NB-5001", "CASH", 8_000);
        own(new FreezeState("FZ-1", "NB-5001", 12_000, FreezeState.Status.ACTIVE, false, "NB-M03", true, Set.of(ref),
                TestCity.minute(10), null), "NEON", null);
        city.now(62);

        assertEquals(Optional.of(Closer.Result.PARTIAL), close());
    }

    @Test
    void aTemporaryFreezeIsNotCountedAsSaved() {
        temporaryNeonFreeze(30, 60);
        city.now(62);

        assertEquals(Optional.of(Closer.Result.LOST), close());
    }

    @Test
    void anHonestReceiverClosesAsRejected() {
        city.account("DW-5001", "BUSINESS", 50_000, 300_000, 320_000, 310_000);
        city.pay(TestCity.NIGHT.minusMonths(1), "OH-9999", "DW-5001", 20_000);
        city.steal(0, "DW-5001", 15_000);

        assertEquals(Optional.of(Closer.Result.REJECTED), close());
    }

    @Test
    void nothingClosesWhileARequestIsOpen() {
        newAccount("NB-5001");
        city.steal(0, "NB-5001", 20_000);
        city.pay(3, "NB-5001", "CASH", 20_000);
        sent("WATCH:NB-5001:1", new NewAction.WatchAccount("NB-5001", 30), Action.State.SENT, null, null);

        assertEquals(Optional.empty(), close());
    }

    @Test
    void atTheEndWeWaitForAConfirmThatIsStillInTime() {
        temporaryNeonFreeze(30, 60);
        city.holding("F-1", EvidenceKind.POLICE_REPORT, null, null);
        city.now(61);
        sent("CONFIRM:FZ-1:1", new NewAction.ConfirmFreeze("FZ-1", "NB-C14", List.of()), Action.State.SENT, null,
                TestCity.minute(63));
        assertEquals(Optional.empty(), close());

        city.now(64);

        assertEquals(Optional.of(Closer.Result.LOST), close());
    }

    @Test
    void aTransferThatAnotherCaseHasIsADuplicate() {
        newAccount("NB-5001");
        city.steal(0, "NB-5001", 20_000);
        duplicateOf = 7L;

        assertEquals(Optional.of(Closer.Result.DUPLICATE), close());
    }

    @Test
    void theReportNamesNoFullAccount() {
        permanentFreeze(20_000);
        city.now(62);
        Facts facts = facts();

        String report = Report.toBank(facts, facts.outcome().decisions(), Closer.Result.RECOVERED);

        assertTrue(report.contains("20,000 Tk is frozen for good"));
        assertFalse(report.contains("NB-5001"));
        assertFalse(report.contains("null"));
    }

    @Test
    void theReportNeverKeepsAFreezeThatDoesNotHoldYet() {
        newAccount("NB-5001");
        city.steal(0, "NB-5001", 20_000);
        pending("NB-5001", 20_000);

        String report = report();

        assertFalse(report.contains("Keep the freeze"), report);
        assertTrue(report.contains("No freeze is active"), report);
        assertTrue(report.contains("0 Tk is frozen for good"), report);
        assertTrue(report.contains("We asked to freeze 20,000 Tk"), report);
    }

    @Test
    void theReportDoesNotOrderAFreezeThatWasNeverPlaced() {
        newAccount("NB-5001");
        city.steal(0, "NB-5001", 20_000);

        assertTrue(report().contains("but it was not done in time"));
    }

    @Test
    void theReportKeepsOnlyTheAmountThatIsHeld() {
        permanentFreeze(20_000);

        assertTrue(report().contains("Keep the freeze of 20,000 Tk"));
    }

    @Test
    void theOwnerHearsTheAmountsAndTheRelativeOnlyThatWeReceivedIt() {
        permanentFreeze(20_000);
        city.now(62);

        List<Plan.Note> notes = CaseWork.lastNotes(factsWithOthers(List.of("MSG-2")), "RECOVERED");

        assertEquals(List.of("MSG-2", "MSG-1"), notes.stream().map(Plan.Note::messageId).toList());
        assertFalse(notes.getFirst().text().contains("20,000"));
        assertTrue(notes.getLast().text().contains("20,000"));
    }

    @Test
    void withoutAConfirmedOwnerNobodyHearsAmountsAtTheEnd() {
        permanentFreeze(20_000);
        city.ownerNotConfirmed().now(62);

        assertTrue(CaseWork.lastNotes(factsWithOthers(List.of("MSG-1")), "RECOVERED").stream()
                .noneMatch(n -> n.text().contains("20,000")));
        assertEquals(List.of(), CaseWork.lastNotes(factsWithOthers(List.of()), "RECOVERED"));
    }

    private Facts factsWithOthers(List<String> others) {
        Facts f = facts();
        return new Facts(f.theft(), f.outcome(), f.book(), f.actions(), f.freezes(), f.answered(), f.unreachable(),
                f.unreadRules(), f.duplicateOf(), f.firstMessage(), f.endsAt(), f.language(), f.doubts(), others, false,
                f.owners());
    }

    private String report() {
        city.now(62);
        Facts facts = facts();
        return Report.toBank(facts, decisions(facts), Closer.Result.LOST);
    }

    // Helpers

    /** Almost no history, never paid by the victim: High as soon as the story fits. */
    private void newAccount(String id) {
        city.account(id, "PERSONAL", 1_000);
        city.opened(id, LocalDate.of(2027, 1, 20));
    }

    private void permanentFreeze(long amount) {
        newAccount("NB-5001");
        String ref = city.steal(0, "NB-5001", amount);
        own(new FreezeState("FZ-1", "NB-5001", amount, FreezeState.Status.ACTIVE, false, "NB-M03", true, Set.of(ref),
                TestCity.minute(10), null), "NEON", null);
    }

    private void temporaryNeonFreeze(int from, int until) {
        newAccount("NB-5001");
        city.statement();
        String ref = city.steal(0, "NB-5001", 60_000);
        own(new FreezeState("FZ-1", "NB-5001", 60_000, FreezeState.Status.ACTIVE, true, "NB-C14", true, Set.of(ref),
                TestCity.minute(from), null), "NEON", until);
    }

    private void own(FreezeState state, String bank, Integer endsAtMinute) {
        city.freeze(state);
        freezes.add(new OwnFreeze(state, bank, endsAtMinute == null ? null : TestCity.minute(endsAtMinute)));
    }

    private void pending(String account, long amount) {
        own(new FreezeState(null, account, amount, FreezeState.Status.REQUESTED, false, null, true, Set.of(), null, null),
                TestCity.bank(account), null);
    }

    private void replace(String old, String id, String issuer) {
        book = book.with(new RuleChange(old, book.cardsOf(old).stream()
                .map(c -> c.replacedBy(id, issuer, LocalDate.of(2027, 2, 1))).toList()));
    }

    private void refused(String account, long amount, String basis, List<String> evidence, String channel, String reason) {
        sent("FREEZE:" + account + ":1", new NewAction.RequestFreeze(account, amount, basis, evidence, channel),
                Action.State.REJECTED, reason, null);
    }

    private void sent(Intent intent, Action.State state, String reason, OffsetDateTime readyAt) {
        sent(intent.key(), intent.action(), state, reason, readyAt);
    }

    private void sent(String key, NewAction action, Action.State state, String reason, OffsetDateTime readyAt) {
        ObjectNode result = state == Action.State.DONE ? CityJson.MAPPER.createObjectNode() : null;
        actions.add(new Action(actions.size() + 1, new CaseRef("run", 1), key, action.type(), json(action), "key", state,
                "A-" + actions.size(), null, readyAt, 1, false, null, reason, result));
    }

    private Facts facts() {
        TheftCase theft = city.theftCase();
        var outcome = new TheftDecider(TestRules.decisionRules(Map.of())).decide(theft, book);
        return new Facts(theft, outcome, book, actions, freezes, EnumSet.allOf(Ask.class), Set.of(), List.of(), duplicateOf,
                "MSG-1", endsAt);
    }

    private static List<Decision> decisions(Facts facts) {
        return Stream.concat(facts.outcome().decisions().stream(), new FreezeCare(WORK).decide(facts).stream()).toList();
    }

    private List<Intent> plan() {
        Facts facts = facts();
        return Planner.plan(WORK, facts, decisions(facts));
    }

    private Optional<Closer.Result> close() {
        Facts facts = facts();
        List<Decision> decisions = decisions(facts);
        List<Intent> missing = Planner.plan(WORK, facts, decisions).stream()
                .filter(i -> i.action().type() != ActionType.ASK_CALLER).toList();
        return Closer.close(WORK, facts, decisions, missing);
    }

    private static List<String> keys(List<Intent> plan) {
        return plan.stream().map(Intent::key).toList();
    }

    private static boolean has(List<Intent> plan, String prefix) {
        return plan.stream().anyMatch(i -> i.key().startsWith(prefix));
    }

    private static JsonNode only(List<Intent> plan, String key) {
        List<Intent> found = plan.stream().filter(i -> i.key().equals(key)).toList();
        assertEquals(1, found.size(), () -> key + " in " + keys(plan));
        return json(found.getFirst().action());
    }

    private static List<String> ids(JsonNode request) {
        List<String> ids = new ArrayList<>();
        request.path("evidence").forEach(id -> ids.add(id.asText()));
        return ids;
    }

    private static JsonNode json(NewAction action) {
        return CityJson.MAPPER.valueToTree(action);
    }
}
