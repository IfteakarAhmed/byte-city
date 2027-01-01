package com.goldenhour.decide;

import static com.goldenhour.TestCity.NIGHT;
import static com.goldenhour.TestCity.minute;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.goldenhour.TestCity;
import com.goldenhour.TestRules;
import com.goldenhour.decide.Decision.Action;
import com.goldenhour.decide.FreezeState.Status;
import com.goldenhour.rules.Evidence;
import com.goldenhour.rules.EvidenceKind;
import com.goldenhour.rules.RuleBook;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ReleaseDeciderTest {
    private static final String HOLDER = "NB-6001";
    private static final String EMPLOYER = "OH-6900";
    private static final ReleaseCase.Caller OWNER = new ReleaseCase.Caller("C-of-" + HOLDER, null, null);
    private static final ReleaseCase.Source TRUE_STORY = new ReleaseCase.Source(true, 42_000L);

    private final RuleBook book = TestRules.book();
    private final TestCity city = new TestCity();
    private ReleaseCase.Caller caller = OWNER;
    private ReleaseCase.Source source = TRUE_STORY;
    private Set<String> stolen = Set.of();
    private Set<String> suspects = Set.of();
    private String basis = "NB-M03";
    private String account = HOLDER;
    private Map<String, Object> changedRules = Map.of();

    @BeforeEach
    void aSalaryAccount() {
        city.account(HOLDER, "SALARY", 5_000, 42_000, 42_000, 42_000);
        for (int month = 3; month > 0; month--) {
            city.pay(NIGHT.minusMonths(month), EMPLOYER, HOLDER, 42_000);
        }
    }

    private Decision decide(long frozen) {
        FreezeState freeze = new FreezeState("FZ-9", account, frozen, Status.ACTIVE, false, basis, false, Set.of(),
                null, null);
        List<Evidence> evidence = source == null ? List.of()
                : List.of(Evidence.of("ST-4", EvidenceKind.STATEMENT, account));
        return new ReleaseDecider(TestRules.decisionRules(changedRules)).decide(new ReleaseCase(caller,
                city.holder(account), city.ledger(account), freeze, source, stolen, suspects, evidence, minute(60)), book);
    }

    @Test
    void releasesASalaryThatTheEmployerPaysEveryMonth() {
        String salary = city.pay(0, EMPLOYER, HOLDER, 42_000);

        Decision d = decide(42_000);

        assertEquals(Action.RELEASE, d.action());
        assertEquals("FZ-9", d.freezeId());
        assertEquals("NB-M03", d.documentId());
        assertEquals(List.of(salary, HOLDER, "ST-4"), d.evidence());
        assertTrue(d.ready());
        assertTrue(d.signals().stream().anyMatch(s -> s.kind() == SignalKind.REGULAR_PATTERN));
    }

    @Test
    void refusesAMuleWhoOwnsTheAccount() {
        String ref = city.pay(0, "DW-3001", HOLDER, 42_000);
        stolen = Set.of(ref);
        assertEquals(Action.REFUSE_RELEASE, decide(42_000).action());
        stolen = Set.of();
        suspects = Set.of("DW-3001");
        assertEquals(Action.REFUSE_RELEASE, decide(42_000).action());
    }

    @Test
    void asksWhereTheMoneyCameFromBeforeDeciding() {
        city.pay(0, EMPLOYER, HOLDER, 42_000);
        source = null;
        Decision d = decide(42_000);
        assertEquals(Action.ASK, d.action());
        assertEquals(List.of(Ask.SOURCE_OF_MONEY), d.ask());
    }

    @Test
    void refusesWhenTheStoryAndTheRecordsDisagree() {
        city.pay(0, "DW-3001", HOLDER, 42_000);
        assertEquals(Action.REFUSE_RELEASE, decide(42_000).action());

        source = new ReleaseCase.Source(false, 42_000L);
        assertEquals(Action.REFUSE_RELEASE, decide(42_000).action());
        source = new ReleaseCase.Source(true, 5_000L);
        assertEquals(Action.REFUSE_RELEASE, decide(42_000).action());
    }

    @Test
    void refusesWhenTheAccountShowsSignsOfFraud() {
        city.pay(0, EMPLOYER, HOLDER, 42_000);
        city.pay(5, "DW-3001", HOLDER, 60_000);
        city.pay(6, "DW-3002", HOLDER, 60_000);
        city.pay(7, "DW-3003", HOLDER, 60_000);
        city.simChanged(HOLDER, NIGHT.minusHours(10));
        city.pay(9, HOLDER, "CASH", 200_000);
        assertEquals(Action.REFUSE_RELEASE, decide(42_000).action());
    }

    @Test
    void someoneElseNeedsTheCodeAndTheRecentActivity() {
        city.pay(0, EMPLOYER, HOLDER, 42_000);
        caller = new ReleaseCase.Caller("C-other", null, null);
        assertEquals(List.of(Ask.ONE_TIME_CODE, Ask.RECENT_ACTIVITY), decide(42_000).ask());
        caller = new ReleaseCase.Caller("C-other", true, false);
        assertEquals(Action.REFUSE_RELEASE, decide(42_000).action());
        caller = new ReleaseCase.Caller("C-other", true, true);
        assertEquals(Action.RELEASE, decide(42_000).action());
    }

    @Test
    void aCorrectCodeAfterAFreshSimChangeProvesNothing() {
        city.pay(0, EMPLOYER, HOLDER, 42_000);
        city.simChanged(HOLDER, NIGHT.minusHours(20));
        caller = new ReleaseCase.Caller("C-other", true, true);
        assertEquals(Action.REFUSE_RELEASE, decide(42_000).action());
        caller = OWNER;
        assertEquals(Action.RELEASE, decide(42_000).action());
    }

    @Test
    void aFreezeWithoutAValidRuleIsADoubtAndNotAReason() {
        String ref = city.pay(0, "DW-3001", HOLDER, 42_000);
        stolen = Set.of(ref);
        basis = "ZZ-01";
        Decision d = decide(42_000);
        assertEquals(Action.REFUSE_RELEASE, d.action());
        assertTrue(d.unsure().stream().anyMatch(u -> u.contains("ZZ-01")));
    }

    @Test
    void refusesWhenTheFrozenPaymentCannotBeFound() {
        assertEquals(Action.REFUSE_RELEASE, decide(990_000).action());
    }

    @Test
    void aSecondPaymentInOneNightDoesNotMakeTheSenderKnown() {
        city.pay(0, "DW-3001", HOLDER, 42_000);
        city.pay(1, "DW-3001", HOLDER, 42_000);
        assertEquals(Action.REFUSE_RELEASE, decide(42_000).action());
    }

    /** A business whose largest earlier payment was 30,000 asks for a payment of stolen money. */
    private void stolenPaymentTo(String id, String type, long amount, long... monthlyIn) {
        account = id;
        basis = "OH-M05";
        caller = new ReleaseCase.Caller("C-of-" + id, null, null);
        source = new ReleaseCase.Source(true, amount);
        city.account(id, type, 60_000, monthlyIn);
        city.pay(NIGHT.minusMonths(1), "OH-6901", id, 30_000);
        stolen = Set.of(city.pay(0, "DW-3001", id, amount));
    }

    @Test
    void anHonestShopGetsItsMoneyBackEvenIfTheBuyerStoleIt() {
        stolenPaymentTo("OH-8001", "BUSINESS", 42_000, 300_000, 280_000, 320_000);

        Decision d = decide(42_000);

        assertEquals(Action.RELEASE, d.action());
        assertEquals(Level.LOW, d.level());
        assertEquals("OH-M05", d.documentId());
        assertTrue(d.ready());
        assertTrue(d.reason().contains("CN-03"));
    }

    @Test
    void anEstablishedShopNeedsNoKnownSenderForAnOrdinaryPayment() {
        stolenPaymentTo("OH-8001", "BUSINESS", 42_000, 300_000, 280_000, 320_000);
        stolen = Set.of();
        assertEquals(Action.RELEASE, decide(42_000).action());

        stolenPaymentTo("OH-8002", "BUSINESS", 60_000, 300_000, 280_000, 320_000);
        stolen = Set.of();
        assertEquals(Action.REFUSE_RELEASE, decide(60_000).action());
    }

    @Test
    void theShopMustStillExplainThePaymentTruthfully() {
        stolenPaymentTo("OH-8001", "BUSINESS", 42_000, 300_000, 280_000, 320_000);
        source = null;
        assertEquals(List.of(Ask.SOURCE_OF_MONEY), decide(42_000).ask());
        source = new ReleaseCase.Source(false, 42_000L);
        assertEquals(Action.REFUSE_RELEASE, decide(42_000).action());
    }

    @Test
    void theSwitchTurnsTheShopExceptionOff() {
        stolenPaymentTo("OH-8001", "BUSINESS", 42_000, 300_000, 280_000, 320_000);
        changedRules = Map.of("decision.honest-shop-keeps-stolen-payment", "false");
        assertEquals(Action.REFUSE_RELEASE, decide(42_000).action());
    }

    @Test
    void aNewShopIsRefusedEvenWithSteadyMonths() {
        stolenPaymentTo("OH-8001", "BUSINESS", 42_000, 300_000, 280_000, 320_000);
        city.opened("OH-8001", NIGHT.toLocalDate().minusDays(60));

        Decision d = decide(42_000);

        assertEquals(Action.REFUSE_RELEASE, d.action());
        assertEquals(Level.LOW, d.level());
    }

    @Test
    void aFakeShopWithoutSteadyMonthsIsRefused() {
        stolenPaymentTo("OH-8001", "BUSINESS", 42_000, 300_000, 2_000, 90_000);
        assertEquals(Action.REFUSE_RELEASE, decide(42_000).action());
    }

    @Test
    void aBusinessAccountWithNoHistoryIsRefused() {
        stolenPaymentTo("OH-8001", "BUSINESS", 42_000);
        assertEquals(Action.REFUSE_RELEASE, decide(42_000).action());
    }

    @Test
    void aShopThatPassedTheMoneyOnFastIsRefused() {
        stolenPaymentTo("OH-8001", "BUSINESS", 42_000, 300_000, 280_000, 320_000);
        city.pay(4, "OH-8001", "CASH", 35_000);
        assertEquals(Action.REFUSE_RELEASE, decide(7_000).action());
    }

    @Test
    void theShopsPaymentMustBeOfOrdinarySize() {
        stolenPaymentTo("OH-8001", "BUSINESS", 45_000, 300_000, 280_000, 320_000);
        assertEquals(Action.RELEASE, decide(45_000).action());
        stolenPaymentTo("OH-8002", "BUSINESS", 45_001, 300_000, 280_000, 320_000);
        assertEquals(Action.REFUSE_RELEASE, decide(45_001).action());
    }

    @Test
    void aLargePaymentOfTheSameNightDoesNotMakeTheSizeOrdinary() {
        city.pay(-5, "DW-3002", "OH-8002", 60_000);
        stolenPaymentTo("OH-8002", "BUSINESS", 60_001, 300_000, 280_000, 320_000);
        assertEquals(Action.REFUSE_RELEASE, decide(60_001).action());
    }

    @Test
    void aShopWhoseEarlierPaymentsWeCannotSeeIsRefused() {
        city.unconnected("SKY");
        stolenPaymentTo("SK-8001", "BUSINESS", 20_000, 300_000, 280_000, 320_000);
        caller = new ReleaseCase.Caller("C-other", true, true);
        assertEquals(Action.REFUSE_RELEASE, decide(20_000).action());
    }

    @Test
    void aPersonalAccountOrAnAgentIsNotAShop() {
        stolenPaymentTo("OH-8003", "PERSONAL", 30_000, 50_000, 48_000, 52_000);
        assertEquals(Action.REFUSE_RELEASE, decide(30_000).action());

        stolenPaymentTo("DW-8004", "AGENT", 9_000, 60_000, 62_000, 58_000);
        Decision agent = decide(9_000);
        assertEquals(Action.REFUSE_RELEASE, agent.action());
        assertTrue(agent.signals().stream().anyMatch(s -> s.kind() == SignalKind.REAL_AGENT));
    }
}
