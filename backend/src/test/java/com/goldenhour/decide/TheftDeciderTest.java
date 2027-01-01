package com.goldenhour.decide;

import static com.goldenhour.TestCity.NIGHT;
import static com.goldenhour.TestCity.VICTIM;
import static com.goldenhour.TestCity.minute;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.goldenhour.TestCity;
import com.goldenhour.TestRules;
import com.goldenhour.decide.Decision.Action;
import com.goldenhour.decide.FreezeState.Status;
import com.goldenhour.rules.EvidenceKind;
import com.goldenhour.rules.RuleBook;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TheftDeciderTest {
    private static final String MULE = "DW-3001";

    private final RuleBook book = TestRules.book();
    private final TheftDecider decider = new TheftDecider(TestRules.decisionRules(Map.of()));
    private final TestCity city = new TestCity();

    private Outcome decide() {
        return decider.decide(city.theftCase(), book);
    }

    private Decision about(String account) {
        List<Decision> found = decide().decisions().stream().filter(d -> account.equals(d.accountId())).toList();
        assertEquals(1, found.size(), () -> "decisions about " + account + ": " + found);
        return found.getFirst();
    }

    private static Set<SignalKind> signals(Decision d) {
        return Set.copyOf(d.signals().stream().map(Signal::kind).toList());
    }

    private static FreezeState freeze(String id, String account, long amount, Status status, String ref, int from) {
        return new FreezeState(id, account, amount, status, false, "DW-C11", true, Set.of(ref), minute(from), null);
    }

    @Test
    void freezesEveryAccountOfTheExampleAndExplainsIt() {
        city.account("NB-7001", "STUDENT", 0, 5_000, 6_000, 5_000).account(MULE, "STUDENT", 0, 5_000, 4_000, 6_000)
                .account("OH-9001", "STUDENT", 0, 5_000, 5_000, 5_000).statement();
        String stolen = city.steal(0, "NB-7001", 85_000);
        city.pay(2, "NB-7001", MULE, 50_000);
        city.pay(3, "NB-7001", "OH-9001", 33_000);
        city.pay(5, MULE, "CASH", 20_000);

        Outcome outcome = decide();

        assertEquals(List.of(2_000L, 30_000L, 33_000L), outcome.decisions().stream().map(Decision::amount).toList());
        assertTrue(outcome.decisions().stream().allMatch(d -> d.action() == Action.FREEZE && d.ready()));
        assertTrue(outcome.toLookUp().isEmpty());
        Decision first = about("NB-7001");
        assertEquals(Level.HIGH, first.level());
        assertEquals("NB-M03", first.documentId());
        assertFalse(first.quote().isBlank());
        assertEquals(List.of(stolen, "NB-7001", "ST-1"), first.evidence());
        assertEquals(first.score(), first.signals().stream().mapToInt(Signal::points).sum());
        assertTrue(signals(first).contains(SignalKind.FAST_EXIT));
    }

    @Test
    void theSameFactsGiveTheSameDecision() {
        city.account(MULE, "PERSONAL", 500, 9_000, 9_000, 9_000);
        city.steal(0, MULE, 40_000);
        city.pay(2, MULE, "CASH", 30_000);
        TheftCase facts = city.theftCase();
        assertEquals(decider.decide(facts, book), decider.decide(facts, book));
    }

    @Test
    void anHonestShopThatSoldAPhoneIsProtected() {
        city.account("NB-7001", "STUDENT", 0, 5_000, 6_000, 5_000)
                .account("OH-8001", "BUSINESS", 60_000, 300_000, 280_000, 320_000);
        city.pay(NIGHT.minusMonths(1), "OH-6901", "OH-8001", 40_000);
        city.steal(0, "NB-7001", 60_000);
        city.pay(4, "NB-7001", "OH-8001", 45_000);

        Decision shop = about("OH-8001");

        assertEquals(Action.PROTECT, shop.action());
        assertEquals(Level.LOW, shop.level());
        assertTrue(signals(shop).containsAll(Set.of(SignalKind.PAID_BY_HIGH, SignalKind.STEADY_BUSINESS)));
    }

    /** An established shop whose largest earlier payment was 30,000. */
    private void shop(String id) {
        city.account(id, "BUSINESS", 60_000, 100_000, 90_000, 110_000);
        city.pay(NIGHT.minusMonths(1), "OH-6901", id, 30_000);
    }

    @Test
    void theShopSignalNeedsAPaymentOfOrdinarySize() {
        shop("OH-8001");
        shop("OH-8002");
        city.steal(0, "OH-8001", 45_000);
        city.steal(1, "OH-8002", 45_001);

        assertEquals(Action.PROTECT, about("OH-8001").action());
        assertTrue(signals(about("OH-8001")).contains(SignalKind.STEADY_BUSINESS));
        assertFalse(signals(about("OH-8002")).contains(SignalKind.STEADY_BUSINESS));
        assertEquals(Action.WATCH, about("OH-8002").action());
    }

    @Test
    void aHugePaymentAloneNeverMakesAnEstablishedShopHigh() {
        shop("OH-8001");
        city.steal(0, "OH-8001", 400_000);

        Decision d = about("OH-8001");

        assertTrue(d.score() >= 4, "the cap must be what keeps it Medium");
        assertEquals(Level.MEDIUM, d.level());
        assertEquals(Action.WATCH, d.action());
        assertTrue(d.unsure().stream().anyMatch(u -> u.contains("counts as Medium")));
    }

    @Test
    void theCappedShopIsFrozenWhenTheMoneyStartsToLeave() {
        shop("OH-8001");
        city.steal(0, "OH-8001", 400_000);
        city.pay(5, "OH-8001", "CASH", 50_000);

        Decision d = about("OH-8001");

        assertEquals(Level.MEDIUM, d.level());
        assertEquals(Action.FREEZE, d.action());
        assertEquals(350_000, d.amount());
    }

    @Test
    void fastExitLiftsTheCap() {
        shop("OH-8001");
        city.steal(0, "OH-8001", 400_000);
        city.pay(5, "OH-8001", "CASH", 250_000);

        assertEquals(Level.HIGH, about("OH-8001").level());
        assertEquals(Action.FREEZE, about("OH-8001").action());
    }

    @Test
    void anotherVictimLiftsTheCap() {
        shop("OH-8001");
        city.steal(0, "OH-8001", 400_000);
        city.reportedBy("C-of-DW-9100", "TX-OTHER", "OH-8001");

        assertEquals(Level.HIGH, about("OH-8001").level());
        assertEquals(Action.FREEZE, about("OH-8001").action());
    }

    @Test
    void aNewOrUnsteadyBusinessGetsNoCap() {
        shop("OH-8001");
        city.opened("OH-8001", NIGHT.toLocalDate().minusDays(60));
        city.account("OH-8002", "BUSINESS", 0, 100_000, 2_000, 60_000);
        city.pay(NIGHT.minusMonths(1), "OH-6901", "OH-8002", 30_000);
        city.steal(0, "OH-8001", 400_000);
        city.steal(1, "OH-8002", 400_000);

        assertEquals(Level.HIGH, about("OH-8001").level());
        assertEquals(Level.HIGH, about("OH-8002").level());
    }

    @Test
    void aPersonalAccountGetsNoCap() {
        city.account("OH-8003", "PERSONAL", 60_000, 50_000, 48_000, 52_000);
        city.steal(0, "OH-8003", 400_000);

        assertEquals(Level.HIGH, about("OH-8003").level());
    }

    @Test
    void aLargePaymentOfTheSameNightDoesNotMakeTheNextOneOrdinary() {
        shop("OH-8001");
        city.pay(-5, "DW-3002", "OH-8001", 50_000);
        city.steal(0, "OH-8001", 50_000);

        assertFalse(signals(about("OH-8001")).contains(SignalKind.STEADY_BUSINESS));
    }

    @Test
    void aShopWhoseEarlierPaymentsWeCannotSeeStaysProtectedAndWeSaySo() {
        city.unconnected("SKY").account("SK-8001", "BUSINESS", 0, 100_000, 90_000, 110_000);
        city.steal(0, "SK-8001", 45_000);
        city.pay(5, "SK-8001", "CASH", 5_000);

        Decision d = about("SK-8001");

        assertEquals(Action.PROTECT, d.action());
        assertTrue(d.unsure().stream().anyMatch(u -> u.contains("earlier payments, so we cannot judge")));
    }

    @Test
    void anAgentWhoPaysOutTheCashIsProtectedAndNotFollowed() {
        city.account("NB-7001", "STUDENT", 0, 5_000, 6_000, 5_000)
                .account("DW-8002", "AGENT", 20_000, 60_000, 62_000, 58_000)
                .account("OH-9001", "PERSONAL", 0, 20_000, 20_000, 20_000);
        city.steal(0, "NB-7001", 45_000);
        city.pay(3, "NB-7001", "DW-8002", 40_000);
        city.pay(4, "DW-8002", "CASH", 9_000);
        city.pay(6, "DW-8002", "OH-9001", 30_000);

        Decision agent = about("DW-8002");

        assertEquals(Action.PROTECT, agent.action());
        assertTrue(signals(agent).contains(SignalKind.REAL_AGENT));
        assertFalse(signals(agent).contains(SignalKind.FAST_EXIT));
        assertTrue(decide().decisions().stream().noneMatch(d -> "OH-9001".equals(d.accountId())));
    }

    @Test
    void anAgentAccountWithoutARealAgentsHistoryGetsNoProtection() {
        city.account("DW-8002", "AGENT", 0, 1_000).statement();
        city.steal(0, "DW-8002", 40_000);
        city.pay(3, "DW-8002", "CASH", 30_000);

        assertEquals(Level.HIGH, about("DW-8002").level());
    }

    @Test
    void aLiarCannotFreezeAnHonestSellerWhoKeepsTheMoney() {
        city.account("NB-8003", "PERSONAL", 12_000, 30_000, 25_000, 28_000).statement();
        city.steal(0, "NB-8003", 22_000);
        city.now(40);

        Decision seller = about("NB-8003");

        assertEquals(Level.MEDIUM, seller.level());
        assertEquals(Action.WATCH, seller.action());
    }

    @Test
    void mediumFreezesWhenTheMoneyStartsToLeaveButOnlyForAConfirmedOwner() {
        city.account("NB-8003", "PERSONAL", 0, 30_000, 25_000, 28_000).statement();
        city.steal(0, "NB-8003", 22_000);
        city.pay(5, "NB-8003", "CASH", 4_000);

        assertEquals(Level.MEDIUM, about("NB-8003").level());
        assertEquals(Action.FREEZE, about("NB-8003").action());
        assertEquals(18_000, about("NB-8003").amount());
        city.ownerNotConfirmed();
        assertEquals(Action.WATCH, about("NB-8003").action());
    }

    @Test
    void aSoldOldAccountWithFastExitIsCaught() {
        city.account("BC-7002", "SALARY", 300, 50_000, 50_000, 50_000).opened("BC-7002", LocalDate.of(2018, 3, 1))
                .simChanged("BC-7002", NIGHT.minusHours(60));
        city.steal(0, "BC-7002", 30_000);
        city.pay(9, "BC-7002", "CASH", 28_000);

        Decision sold = about("BC-7002");

        assertEquals(Level.HIGH, sold.level());
        assertEquals(Action.FREEZE, sold.action());
        assertEquals(2_000, sold.amount());
        assertTrue(signals(sold).containsAll(Set.of(SignalKind.FAST_EXIT, SignalKind.SIM_OR_PHONE_WITH_FAST_EXIT)));
    }

    @Test
    void aFreshSimOrASharedPhoneAloneIsNoSign() {
        city.account("BC-7002", "SALARY", 300, 50_000, 50_000, 50_000).simChanged("BC-7002", NIGHT.minusHours(5))
                .samePhone("BC-7002", MULE);
        city.steal(0, "BC-7002", 30_000);

        assertFalse(signals(about("BC-7002")).contains(SignalKind.SIM_OR_PHONE_WITH_FAST_EXIT));
    }

    @Test
    void dealtBeforeHelpsTheHolderOnHopOne() {
        city.unconnected("BCB").unconnected("SKY").account("SK-4001", "PERSONAL", 0, 30_000, 30_000, 30_000);
        city.pay(NIGHT.minusMonths(1), VICTIM, "SK-4001", 7_000);
        city.steal(0, "SK-4001", 20_000);

        Decision d = about("SK-4001");

        assertTrue(signals(d).contains(SignalKind.PAID_BEFORE));
        assertEquals(Action.PROTECT, d.action());
        assertTrue(d.unsure().stream().anyMatch(u -> u.contains("who paid whom")));
    }

    @Test
    void dealtBeforeBetweenTwoSuspectsProvesNothing() {
        city.unconnected("SKY").account("NB-7001", "STUDENT", 0, 5_000, 6_000, 5_000)
                .account("SK-4001", "STUDENT", 0, 5_000, 5_000, 5_000);
        city.pay(NIGHT.minusMonths(1), "NB-7001", "SK-4001", 7_000);
        city.steal(0, "NB-7001", 60_000);
        city.pay(2, "NB-7001", "SK-4001", 55_000);

        Decision second = about("SK-4001");

        assertFalse(signals(second).contains(SignalKind.PAID_BEFORE));
        assertEquals(Level.HIGH, second.level());
    }

    @Test
    void twoTheftsInOneNightDoNotMakeTheThiefAnOldFriend() {
        city.unconnected("BCB").unconnected("SKY").account("SK-4001", "PERSONAL", 0, 30_000, 30_000, 30_000);
        city.steal(0, "SK-4001", 20_000);
        city.steal(3, "SK-4001", 20_000);

        assertTrue(signals(about("SK-4001")).contains(SignalKind.NEVER_PAID_BEFORE));
    }

    @Test
    void theVictimsOwnLedgerBeatsTheDealtBeforeFlag() {
        city.unconnected("SKY").account("SK-4001", "PERSONAL", 0, 30_000, 30_000, 30_000);
        city.pay(NIGHT.minusMonths(1), "SK-4001", VICTIM, 50);
        city.steal(0, "SK-4001", 20_000);

        assertTrue(signals(about("SK-4001")).contains(SignalKind.NEVER_PAID_BEFORE));
    }

    @Test
    void twoVictimsOfOneMuleGetTheirOwnMoneyEach() {
        TestCity first = twoVictims();
        String a = first.steal(0, MULE, 40_000);
        String b = first.pay(5, "OH-9100", MULE, 30_000);
        first.reportedBy("C-of-OH-9100", b, MULE);
        TestCity second = twoVictims();
        second.pay(0, VICTIM, MULE, 40_000);
        second.steal(5, "OH-9100", MULE, 30_000);
        second.reportedBy("C-of-" + VICTIM, a, MULE);

        Decision one = only(first.now(8));
        Decision two = only(second.now(8));

        assertTrue(signals(one).contains(SignalKind.OTHER_VICTIM));
        assertEquals(List.of(Action.FREEZE, Action.FREEZE), List.of(one.action(), two.action()));
        assertEquals(List.of(40_000L, 30_000L), List.of(one.amount(), two.amount()));
    }

    private static TestCity twoVictims() {
        return new TestCity().account(MULE, "PERSONAL", 0, 20_000, 20_000, 20_000)
                .account("OH-9100", "SALARY", 200_000, 40_000, 40_000, 40_000);
    }

    private Decision only(TestCity other) {
        return decider.decide(other.theftCase(), book).decisions().getFirst();
    }

    @Test
    void theSameVictimOrTheHolderIsNoIndependentVictim() {
        city.account(MULE, "PERSONAL", 0, 20_000, 20_000, 20_000);
        city.steal(0, MULE, 40_000);
        city.reportedBy("C-of-" + VICTIM, "TX-OTHER", MULE).reportedBy("C-of-" + MULE, "TX-OTHER2", MULE);

        assertFalse(signals(about(MULE)).contains(SignalKind.OTHER_VICTIM));
    }

    @Test
    void doelGetsSeveralRequestsAndBcbWaitsForTheApproval() {
        city.account(MULE, "STUDENT", 0, 5_000, 5_000, 5_000).account("BC-7002", "STUDENT", 0, 5_000, 5_000, 5_000);
        city.steal(0, MULE, 120_000);
        city.steal(1, "BC-7002", 100_001);

        assertEquals(List.of(50_000L, 50_000L, 20_000L), about(MULE).requests());
        assertEquals(List.of(EvidenceKind.APPROVAL), about("BC-7002").missing());
        assertFalse(about("BC-7002").ready());
        city.holding("AP-7", EvidenceKind.APPROVAL, "BC-7002", 100_001L);
        assertTrue(about("BC-7002").ready());
    }

    @Test
    void aTemporaryNeonFreezeAsksForThePoliceReportAtOnce() {
        city.account("NB-7001", "STUDENT", 0, 5_000, 6_000, 5_000).story(Story.Kind.THEFT, null);
        city.steal(0, "NB-7001", 60_000);
        city.pay(1, "NB-7001", "CASH", 34_000);

        Decision d = about("NB-7001");

        assertEquals("NB-C14", d.documentId());
        assertEquals(List.of(EvidenceKind.STATEMENT), d.missing());
        assertEquals(List.of(Ask.HOW_IT_HAPPENED, Ask.POLICE_REPORT), d.ask());
    }

    @Test
    void neverFreezesMoreThanTheUnfrozenBalanceOrTwice() {
        city.account(MULE, "STUDENT", 0, 5_000, 5_000, 5_000);
        String ref = city.steal(0, MULE, 90_000);
        city.now(10);
        city.freeze(new FreezeState("FZ-OLD", MULE, 15_000, Status.ACTIVE, false, null, false, Set.of(), null, null));
        assertEquals(75_000, about(MULE).amount());
        assertTrue(about(MULE).unsure().stream().anyMatch(u -> u.contains("unfrozen balance")));

        city.freeze(new FreezeState(null, MULE, 50_000, Status.REQUESTED, false, "DW-C11", true, Set.of(ref), null, null));
        assertEquals(List.of(25_000L), about(MULE).requests());

        city.freeze(freeze("FZ-2", MULE, 25_000, Status.STARTING, ref, 9));
        assertEquals(Action.KEEP, about(MULE).action());
    }

    @Test
    void aLapsedFreezeIsAskedForAgain() {
        city.account(MULE, "STUDENT", 0, 5_000, 5_000, 5_000);
        String ref = city.steal(0, MULE, 40_000);
        city.now(50).freeze(new FreezeState("FZ-1", MULE, 40_000, Status.LAPSED, true, "DW-C11", true, Set.of(ref),
                minute(5), minute(35)));
        assertEquals(40_000, about(MULE).amount());
        assertEquals(Action.FREEZE, about(MULE).action());
    }

    @Test
    void newFactsThatClearTheHolderLiftOurFreeze() {
        city.account(MULE, "BUSINESS", 0, 300_000, 280_000, 320_000).statement();
        String ref = city.steal(0, MULE, 40_000);
        city.now(10).freeze(freeze("FZ-1", MULE, 40_000, Status.ACTIVE, ref, 6));

        Decision d = about(MULE);

        assertEquals(Action.RELEASE, d.action());
        assertEquals("FZ-1", d.freezeId());
        assertEquals("DW-M02", d.documentId());
        assertTrue(d.ready());
    }

    @Test
    void aWrongNumberOrAQuarrelIsNotATheft() {
        city.account(MULE, "STUDENT", 0, 5_000, 5_000, 5_000).statement();
        String ref = city.steal(0, MULE, 40_000);
        city.story(Story.Kind.DISPUTE, false);
        assertEquals(List.of(Action.REJECT), decide().decisions().stream().map(Decision::action).toList());

        city.story(Story.Kind.WRONG_NUMBER, false).freeze(freeze("FZ-1", MULE, 40_000, Status.ACTIVE, ref, 6));
        assertEquals(List.of(Action.REJECT, Action.RELEASE), decide().decisions().stream().map(Decision::action).toList());
    }

    @Test
    void asksWhenTheTransferIsNotInTheRecords() {
        Decision d = decider.decide(city.theftCase(), book).decisions().getFirst();
        assertEquals(Action.ASK, d.action());
        assertTrue(d.ask().contains(Ask.TRANSACTION_ID));
    }

    @Test
    void forgivesOneWrongDetailAndUsesTheAmountInTheRecords() {
        city.account(MULE, "STUDENT", 0, 5_000, 5_000, 5_000);
        city.steal(0, MULE, 40_000);
        city.claims(new Claim(90_000L, minute(10), VICTIM, MULE));
        assertEquals(40_000, about(MULE).amount());
        assertTrue(about(MULE).unsure().stream().anyMatch(u -> u.contains("90000")));

        city.claims(new Claim(90_000L, minute(10), VICTIM, "OH-1111"));
        assertEquals(Action.ASK, decide().decisions().getFirst().action());
        city.claims(new Claim(40_000L, minute(0), "NB-2222", MULE));
        assertEquals(Action.ASK, decide().decisions().getFirst().action());
    }

    @Test
    void asksForTheLookUpsThatAreStillMissing() {
        city.steal(0, MULE, 40_000);
        Outcome outcome = decide();
        assertEquals(Set.of(MULE), outcome.toLookUp());
        assertTrue(outcome.decisions().isEmpty());
    }

    @Test
    void everySignalNeedsPointsInTheConfiguration() {
        DecisionRules rules = TestRules.decisionRules(Map.of());
        assertEquals(Set.of(SignalKind.values()), rules.points().keySet());
    }

    /** Hop 1 is High by fast exit. The second holder keeps the money, inside its bank's usual range. */
    private Decision secondHolder(String type, long amount, long... earlierMonths) {
        city.account("NB-7001", "STUDENT", 0, 5_000, 6_000, 5_000).account("OH-9001", type, 0, earlierMonths);
        city.steal(0, "NB-7001", 31_000);
        city.pay(3, "NB-7001", "OH-9001", amount);
        assertEquals(Level.HIGH, about("NB-7001").level());
        return about("OH-9001");
    }

    private static long farAboveCount(Decision d) {
        return d.signals().stream().filter(s -> s.kind() == SignalKind.FAR_ABOVE_USUAL).count();
    }

    @Test
    void threeTimesItsOwnBestMonthFromAHighAccountIsFrozenAtOnce() {
        Decision d = secondHolder("PERSONAL", 30_000, 10_000, 8_000, 9_000);

        assertEquals(Set.of(SignalKind.PAID_BY_HIGH, SignalKind.FAR_ABOVE_USUAL), signals(d));
        assertEquals(Level.HIGH, d.level());
        assertEquals(Action.FREEZE, d.action());
        assertEquals(30_000, d.amount());
        assertTrue(d.signals().stream().anyMatch(s -> s.text().contains("own earlier months, and it was paid by")));
    }

    @Test
    void justUnderThreeTimesItsOwnBestMonthStaysMediumButTheHighPayerIsASign() {
        Decision d = secondHolder("PERSONAL", 29_999, 10_000, 8_000, 9_000);

        assertEquals(Set.of(SignalKind.PAID_BY_HIGH), signals(d));
        assertEquals(Level.MEDIUM, d.level());
        assertEquals(Action.FREEZE, d.action());
    }

    @Test
    void anHonestSellerOnHopOneDoesNotGetTheWiderSignal() {
        city.account("NB-8003", "PERSONAL", 12_000, 5_000, 4_000, 6_000).statement();
        city.steal(0, "NB-8003", 30_000);

        Decision seller = about("NB-8003");

        assertEquals(0, farAboveCount(seller));
        assertEquals(Level.MEDIUM, seller.level());
    }

    // Medium, and the money is still there: freeze at once only when the holder's own records show a sign

    /** A personal account on hop 1 whose earlier months were about 30,000. */
    private Decision quietHolder(long stolen) {
        city.account("NB-8003", "PERSONAL", 12_000, 30_000, 25_000, 28_000).statement();
        city.steal(0, "NB-8003", stolen);
        return about("NB-8003");
    }

    @Test
    void moneyFarAboveItsOwnMonthsIsFrozenBeforeItLeaves() {
        assertEquals(Action.WATCH, quietHolder(89_999).action());
        city.steal(1, "NB-8003", 1);

        Decision d = about("NB-8003");

        assertEquals(Level.MEDIUM, d.level());
        assertEquals(Action.FREEZE, d.action());
        assertEquals(90_000, d.amount());
        assertTrue(d.reason().contains("City Notice 2"));
        assertTrue(d.reason().contains("best earlier month"));
        assertTrue(decide().mayHold().contains("NB-8003"));
    }

    @Test
    void severalFirstTimeSendersAreASign() {
        assertEquals(Action.WATCH, quietHolder(22_000).action());
        city.pay(1, "OH-6001", "NB-8003", 500);
        city.pay(2, "OH-6002", "NB-8003", 500);

        assertEquals(Action.FREEZE, about("NB-8003").action());
        assertEquals(22_000, about("NB-8003").amount());
    }

    @Test
    void aSignIsNotEnoughWithoutAConfirmedOwnerAndAStoryThatFits() {
        quietHolder(90_000);
        city.story(Story.Kind.THEFT, null);
        assertEquals(Action.WATCH, about("NB-8003").action());

        city.story(Story.Kind.THEFT, true).ownerNotConfirmed();
        assertEquals(Action.WATCH, about("NB-8003").action());
    }

    @Test
    void aHolderTheVictimPaidBeforeIsNotFrozenOnASign() {
        city.pay(NIGHT.minusMonths(1), VICTIM, "OH-9001", 2_000);

        Decision d = secondHolder("PERSONAL", 29_999, 10_000, 8_000, 9_000);

        assertEquals(Level.MEDIUM, d.level());
        assertEquals(Action.WATCH, d.action());
    }

    @Test
    void aShopIsNotFrozenOnASignHoweverLargeThePayment() {
        shop("OH-8001");
        city.steal(0, "OH-8001", 400_000);
        city.pay(1, "OH-6001", "OH-8001", 500);
        city.pay(2, "OH-6002", "OH-8001", 500);

        assertEquals(Action.WATCH, about("OH-8001").action());
        assertTrue(decide().mayHold().isEmpty());
    }

    @Test
    void aReportThatTurnsOutToBeADisputeReleasesTheMoney() {
        assertEquals(Action.FREEZE, quietHolder(90_000).action());
        String ref = city.thefts().getFirst().ref();
        city.freeze(freeze("FZ-1", "NB-8003", 90_000, Status.ACTIVE, ref, 6)).now(12);
        assertEquals(Action.KEEP, about("NB-8003").action());

        city.story(Story.Kind.DISPUTE, false);

        List<Decision> after = decide().decisions();
        assertEquals(List.of(Action.REJECT, Action.RELEASE), after.stream().map(Decision::action).toList());
        assertEquals("FZ-1", after.getLast().freezeId());
        assertEquals(90_000, after.getLast().amount());
        assertTrue(after.getLast().ready());
    }

    @Test
    void aHolderPaidByAMediumAccountDoesNotGetTheWiderSignal() {
        city.account("NB-8003", "PERSONAL", 50_000, 60_000, 60_000, 60_000)
                .account("OH-9001", "PERSONAL", 0, 5_000, 4_000, 5_000);
        city.steal(0, "NB-8003", 40_000);
        city.pay(3, "NB-8003", "OH-9001", 18_000);

        assertEquals(Level.MEDIUM, about("NB-8003").level());
        assertEquals(0, farAboveCount(about("OH-9001")));
    }

    @Test
    void farAboveUsualCountsOnceWhenBothTestsAreMet() {
        city.account("NB-7001", "STUDENT", 0, 5_000, 6_000, 5_000).account("OH-9001", "STUDENT", 0, 5_000, 5_000, 5_000);
        city.steal(0, "NB-7001", 900_000);
        city.pay(3, "NB-7001", "OH-9001", 890_000);

        Decision d = about("OH-9001");

        assertEquals(1, farAboveCount(d));
        assertEquals(4, d.score());
        assertTrue(d.signals().stream().anyMatch(s -> s.text().contains("usual range")));
    }

    @Test
    void aRealAgentPaidByAHighAccountStaysProtected() {
        city.account("NB-7001", "STUDENT", 0, 5_000, 6_000, 5_000)
                .account("DW-8002", "AGENT", 20_000, 12_000, 11_000, 12_000);
        city.steal(0, "NB-7001", 42_000);
        city.pay(4, "NB-7001", "DW-8002", 39_000);

        Decision agent = about("DW-8002");

        assertEquals(Set.of(SignalKind.PAID_BY_HIGH, SignalKind.FAR_ABOVE_USUAL, SignalKind.REAL_AGENT), signals(agent));
        assertEquals(Action.PROTECT, agent.action());
    }

    @Test
    void theShopCapAlsoHoldsWhenAHighAccountPaidTheShop() {
        shop("OH-8001");
        city.account("NB-7001", "STUDENT", 0, 5_000, 6_000, 5_000);
        city.steal(0, "NB-7001", 400_000);
        city.pay(3, "NB-7001", "OH-8001", 390_000);

        Decision d = about("OH-8001");

        assertEquals(1, farAboveCount(d));
        assertEquals(4, d.score());
        assertEquals(Level.MEDIUM, d.level());
        assertEquals(Action.WATCH, d.action());
    }
}
