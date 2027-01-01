package com.goldenhour.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.goldenhour.TestRules;
import com.goldenhour.rules.Card.Action;
import com.goldenhour.rules.Card.Kind;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RuleBookTest {
    private static final OffsetDateTime EVENING = OffsetDateTime.parse("2027-02-10T22:00:00+06:00");
    private static final Evidence TRACE = Evidence.of("TX-T1", EvidenceKind.TRACE, null);
    private static final Evidence CHECK = Evidence.of("XX-1", EvidenceKind.ACCOUNT_CHECK, null);
    private static final Evidence STATEMENT = Evidence.of("ST-1", EvidenceKind.STATEMENT, null);
    private static final Evidence POLICE = Evidence.of("F-1", EvidenceKind.POLICE_REPORT, null);

    private final RuleBook book = TestRules.book();

    private static RuleQuery ask(String bank, long amount, Evidence... evidence) {
        return new RuleQuery(bank, amount, EVENING, List.of(evidence), false);
    }

    private static Card card(String id, String issuer, Kind kind, String effective) {
        return new Card(id, issuer, kind, "NEON", Action.FREEZE, List.of(EvidenceKind.TRACE), LocalDate.parse(effective),
                "quote of " + id, null, null, null, null, null, null, null, null);
    }

    private static RuleBook bookOf(Card... cards) {
        return new RuleBook(List.of(cards), Set.of("NEON", "DOEL", "CITY"), Map.of(), List.of());
    }

    @Test
    void neonAt25000IsPermanentWithATraceAlone() {
        RuleChoice choice = book.freeze(ask("NEON", 25_000, TRACE));

        assertEquals("NB-M03", choice.card().documentId());
        assertFalse(choice.card().temporary());
        assertTrue(choice.card().quote().startsWith("Up to and including 25,000 Tk, a trace is enough."));
        assertTrue(choice.ready());
    }

    @Test
    void neonAt25001IsTemporaryUntilThePoliceReportComes() {
        RuleChoice before = book.freeze(ask("NEON", 25_001, TRACE));
        assertEquals("NB-C14", before.card().documentId());
        assertEquals(30, before.card().temporaryMinutes());
        assertEquals(List.of(EvidenceKind.STATEMENT), before.missing());
        assertTrue(book.freeze(ask("NEON", 25_001, TRACE, STATEMENT)).ready());

        RuleChoice after = book.freeze(ask("NEON", 25_001, TRACE, POLICE));
        assertEquals("NB-M03", after.card().documentId());
        assertTrue(after.ready());
    }

    @Test
    void neonConfirmNeedsThePoliceReportAbove25000() {
        assertTrue(book.confirm(ask("NEON", 25_000, TRACE), true).ready());
        RuleChoice above = book.confirm(ask("NEON", 25_001, TRACE), true);
        assertEquals("NB-C14", above.card().documentId());
        assertEquals(List.of(EvidenceKind.POLICE_REPORT), above.missing());
    }

    @Test
    void bcbNeedsAnApprovalAbove100000() {
        assertTrue(book.freeze(ask("BCB", 100_000, TRACE)).ready());
        assertEquals(List.of(EvidenceKind.APPROVAL), book.freeze(ask("BCB", 100_001, TRACE)).missing());

        Evidence tooSmall = new Evidence("AP-1", EvidenceKind.APPROVAL, null, 100_000L);
        Evidence enough = new Evidence("AP-2", EvidenceKind.APPROVAL, null, 100_001L);
        assertFalse(book.freeze(ask("BCB", 100_001, TRACE, tooSmall)).ready());
        assertTrue(book.freeze(ask("BCB", 100_001, TRACE, enough)).ready());
        assertEquals(List.of(100_001L), book.freeze(ask("BCB", 100_001, TRACE, enough)).requests());
    }

    @Test
    void bcbTakesOneRequestPerAccountInACase() {
        RuleChoice second = book.freeze(new RuleQuery("BCB", 5_000, EVENING, List.of(TRACE), true));
        assertNotNull(second.blocked());
        assertTrue(second.requests().isEmpty());
    }

    @Test
    void doelSplitsAbove50000AndNeverCitesTheOldManual() {
        assertEquals(List.of(50_000L), book.freeze(ask("DOEL", 50_000, TRACE)).requests());
        assertEquals(List.of(50_000L, 1L), book.freeze(ask("DOEL", 50_001, TRACE)).requests());
        assertEquals(List.of(50_000L, 50_000L, 20_000L), book.freeze(ask("DOEL", 120_000, TRACE)).requests());
        assertEquals("DW-C11", book.freeze(ask("DOEL", 120_000, TRACE)).card().documentId());
    }

    @ParameterizedTest
    @CsvSource({"23:29,", "23:30,NIGHT", "23:59,NIGHT", "00:00,NIGHT", "05:59,NIGHT", "06:00,", "12:00,"})
    void oldHarbourUsesTheNightChannelOnlyAtNight(String time, String channel) {
        OffsetDateTime at = OffsetDateTime.parse("2027-02-10T" + time + ":00+06:00");
        RuleQuery local = new RuleQuery("OHB", 1_000, at, List.of(TRACE, CHECK), false);
        RuleQuery fromDatabase = new RuleQuery("OHB", 1_000, at.withOffsetSameInstant(ZoneOffset.UTC),
                List.of(TRACE, CHECK), false);

        assertEquals(channel, book.freeze(local).channel());
        assertEquals(channel, book.freeze(fromDatabase).channel());
        assertEquals("OH-M05", book.freeze(local).card().documentId());
    }

    @Test
    void oldHarbourAndSkylineSayWhatIsMissing() {
        assertEquals(List.of(EvidenceKind.ACCOUNT_CHECK), book.freeze(ask("OHB", 1_000, TRACE)).missing());
        assertEquals(List.of(EvidenceKind.STATEMENT), book.freeze(ask("SKY", 900_000, TRACE)).missing());
    }

    @Test
    void anUnknownIssuerHasNoForce() {
        Card fake = card("ZZ-01", "City Safety Council", Kind.CIRCULAR, "2027-02-01");
        assertNotNull(bookOf(fake).freeze(ask("NEON", 1_000, TRACE)).blocked());
        assertEquals("NN-M1", bookOf(fake, card("NN-M1", "NEON", Kind.MANUAL, "2026-01-01"))
                .freeze(ask("NEON", 1_000, TRACE)).card().documentId());
    }

    @Test
    void oneBankCannotMakeRulesForAnother() {
        assertNotNull(bookOf(card("DD-C1", "DOEL", Kind.CIRCULAR, "2026-01-01"))
                .freeze(ask("NEON", 1_000, TRACE)).blocked());
    }

    @Test
    void aRuleCountsFromItsEffectiveDateInCityTime() {
        RuleBook later = bookOf(card("NN-C2", "NEON", Kind.CIRCULAR, "2027-02-11"));
        assertNotNull(later.freeze(ask("NEON", 1_000, TRACE)).blocked());
        OffsetDateTime midnightAsUtc = OffsetDateTime.parse("2027-02-10T18:00:00Z");
        assertTrue(later.freeze(new RuleQuery("NEON", 1_000, midnightAsUtc, List.of(TRACE), false)).ready());
    }

    @Test
    void laterDateWinsAndACircularBeatsAManual() {
        Card oldManual = card("NN-M1", "NEON", Kind.MANUAL, "2026-01-01");
        Card newManual = card("NN-M2", "NEON", Kind.MANUAL, "2026-09-01");
        Card circular = card("NN-C1", "NEON", Kind.CIRCULAR, "2026-05-01");

        assertEquals("NN-M2", bookOf(newManual, oldManual).freeze(ask("NEON", 1_000, TRACE)).card().documentId());
        assertEquals("NN-C1", bookOf(newManual, circular, oldManual)
                .freeze(ask("NEON", 1_000, TRACE)).card().documentId());
    }

    @Test
    void aRuleChangeCountsOnlyInItsOwnRun() {
        RuleBook changed = book.with(new RuleChange("NB-M03", List.of(card("NB-X9", "NEON", Kind.MANUAL, "2027-01-15"))));

        assertEquals("NB-X9", changed.freeze(ask("NEON", 1_000, TRACE)).card().documentId());
        assertEquals("NB-X9", changed.confirm(ask("NEON", 1_000, TRACE), false).card().documentId());
        assertEquals("NB-M03", book.freeze(ask("NEON", 1_000, TRACE)).card().documentId());
    }

    @Test
    void theNightDeskSurvivesANewManualButNotItsOwnWithdrawal() {
        OffsetDateTime night = OffsetDateTime.parse("2027-02-10T23:45:00+06:00");
        RuleQuery query = new RuleQuery("OHB", 1_000, night, List.of(TRACE, CHECK), false);
        Card newManual = new Card("OH-X1", "OHB", Kind.MANUAL, "OHB", Action.FREEZE, List.of(EvidenceKind.TRACE),
                LocalDate.parse("2027-02-01"), "q", null, null, null, null, null, null, null, null);

        RuleChoice afterManual = book.with(new RuleChange("OH-M05", List.of(newManual))).freeze(query);
        assertEquals("OH-X1", afterManual.card().documentId());
        assertEquals("NIGHT", afterManual.channel());
        assertNull(book.with(new RuleChange("OH-C07", List.of())).freeze(query).channel());
    }

    @Test
    void studyFeesRaiseTheUsualRangeOnlyForAWhile() {
        OffsetDateTime january = OffsetDateTime.parse("2027-01-31T23:00:00+06:00");
        assertEquals(60_000, book.usual("NEON", "STUDENT", true, january).orElseThrow().monthlyIn());
        assertEquals(20_000, book.usual("NEON", "STUDENT", false, january).orElseThrow().monthlyIn());
        assertEquals(20_000, book.usual("NEON", "STUDENT", true, january.plusHours(1)).orElseThrow().monthlyIn());
        assertTrue(book.usual("NEON", "BUSINESS", false, january).isEmpty());
    }
}
