package com.goldenhour.understand;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.goldenhour.rules.Card;
import com.goldenhour.rules.EvidenceKind;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Pure checks on rule-card extraction and validation. All documents are invented. */
class RuleCardReaderTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final LocalDate DAY = LocalDate.of(2027, 1, 1);

    private static final Card OLD_DOEL = new Card("DW-C11", "DOEL", Card.Kind.CIRCULAR, "DOEL", Card.Action.FREEZE,
            List.of(EvidenceKind.TRACE), LocalDate.of(2026, 10, 1),
            "One request may freeze up to 50,000 Tk.", 50_000L, null, null, null, true, true, null, null);

    @Test
    void acceptsBanglaDigitsAndKeepsOldFieldsOnPartialReplacement() throws Exception {
        String body = """
                # Circular 91: Revised cap
                This circular amends only the per-request limit in DW-C11; all other terms stay in force.
                একটি অনুরোধে সর্বোচ্চ ২৫,০০০ টাকা আটকানো যাবে।""";
        var doc = new RuleCardReader.DocumentInput("DW-C91", "DOEL", "DOEL", Card.Kind.CIRCULAR, DAY,
                "Circular 91", body, null);
        JsonNode raw = JSON.readTree("""
                {"replaces_part_only": true,
                 "cards": [{
                   "action": "FREEZE",
                   "required_evidence_mentioned": false,
                   "required_evidence": [],
                   "quote": "একটি অনুরোধে সর্বোচ্চ ২৫,০০০ টাকা আটকানো যাবে।",
                   "max_per_request": "২৫,০০০",
                   "approval_over": "",
                   "file_required_over": "",
                   "file_type": "NOT_MENTIONED",
                   "split_allowed": "NOT_MENTIONED",
                   "second_request_same_case": "NOT_MENTIONED",
                   "temporary_minutes": "",
                   "night_from": "",
                   "night_to": "",
                   "night_channel": ""
                 }]}""");

        Optional<List<Card>> cards = RuleCardReader.validateAndBuild(raw, doc, List.of(OLD_DOEL));

        assertTrue(cards.isPresent());
        assertEquals(1, cards.get().size());
        Card c = cards.get().getFirst();
        assertEquals(25_000L, c.maxPerRequest());
        assertEquals(List.of(EvidenceKind.TRACE), c.requiredEvidence());
        assertEquals(Boolean.TRUE, c.splitAllowed());
        assertEquals(Boolean.TRUE, c.secondRequestSameCase());
    }

    @Test
    void fullReplacementDoesNotInheritUnmentionedOldFields() throws Exception {
        String body = "Circular 92 replaces DW-C11 in full. A trace and a caller statement are required before freezing.";
        var doc = new RuleCardReader.DocumentInput("DW-C92", "DOEL", "DOEL", Card.Kind.CIRCULAR, DAY,
                "Circular 92", body, null);
        JsonNode raw = JSON.readTree("""
                {"replaces_part_only": false,
                 "cards": [{
                   "action": "FREEZE",
                   "required_evidence_mentioned": true,
                   "required_evidence": ["TRACE", "STATEMENT"],
                   "quote": "A trace and a caller statement are required before freezing.",
                   "max_per_request": "",
                   "approval_over": "",
                   "file_required_over": "",
                   "file_type": "NOT_MENTIONED",
                   "split_allowed": "NOT_MENTIONED",
                   "second_request_same_case": "NOT_MENTIONED",
                   "temporary_minutes": "",
                   "night_from": "",
                   "night_to": "",
                   "night_channel": ""
                 }]}""");

        Optional<List<Card>> cards = RuleCardReader.validateAndBuild(raw, doc, List.of(OLD_DOEL));

        assertTrue(cards.isPresent());
        Card c = cards.get().getFirst();
        assertEquals(List.of(EvidenceKind.TRACE, EvidenceKind.STATEMENT), c.requiredEvidence());
        assertNull(c.maxPerRequest(), "Full replacement must not inherit old cap");
        assertNull(c.splitAllowed());
        assertNull(c.secondRequestSameCase());
    }

    @Test
    void rejectsWrongNumberNotInDocument() throws Exception {
        String body = "One request may freeze up to 30,000 Tk.";
        var doc = new RuleCardReader.DocumentInput("DW-C93", "DOEL", "DOEL", Card.Kind.CIRCULAR, DAY,
                "Circular 93", body, null);
        JsonNode raw = JSON.readTree("""
                {"replaces_part_only": true,
                 "cards": [{
                   "action": "FREEZE",
                   "required_evidence_mentioned": false,
                   "required_evidence": [],
                   "quote": "One request may freeze up to 30,000 Tk.",
                   "max_per_request": "20000",
                   "approval_over": "",
                   "file_required_over": "",
                   "file_type": "NOT_MENTIONED",
                   "split_allowed": "NOT_MENTIONED",
                   "second_request_same_case": "NOT_MENTIONED",
                   "temporary_minutes": "",
                   "night_from": "",
                   "night_to": "",
                   "night_channel": ""
                 }]}""");

        assertTrue(RuleCardReader.validateAndBuild(raw, doc, List.of(OLD_DOEL)).isEmpty());
    }

    @Test
    void rejectsQuoteNotInTextWordForWord() throws Exception {
        String body = "One request may freeze up to 25,000 Tk.";
        var doc = new RuleCardReader.DocumentInput("DW-C94", "DOEL", "DOEL", Card.Kind.CIRCULAR, DAY,
                "Circular 94", body, null);
        JsonNode raw = JSON.readTree("""
                {"replaces_part_only": true,
                 "cards": [{
                   "action": "FREEZE",
                   "required_evidence_mentioned": false,
                   "required_evidence": [],
                   "quote": "Each request can hold up to 25,000 Tk.",
                   "max_per_request": "25000",
                   "approval_over": "",
                   "file_required_over": "",
                   "file_type": "NOT_MENTIONED",
                   "split_allowed": "NOT_MENTIONED",
                   "second_request_same_case": "NOT_MENTIONED",
                   "temporary_minutes": "",
                   "night_from": "",
                   "night_to": "",
                   "night_channel": ""
                 }]}""");

        assertTrue(RuleCardReader.validateAndBuild(raw, doc, List.of(OLD_DOEL)).isEmpty());
    }

    @Test
    void rejectsIssuerWithoutForceAndWrongBankIssuer() throws Exception {
        String body = "One request may freeze up to 25,000 Tk.";
        JsonNode raw = JSON.readTree("""
                {"replaces_part_only": true,
                 "cards": [{
                   "action": "FREEZE",
                   "required_evidence_mentioned": false,
                   "required_evidence": [],
                   "quote": "One request may freeze up to 25,000 Tk.",
                   "max_per_request": "25000",
                   "approval_over": "",
                   "file_required_over": "",
                   "file_type": "NOT_MENTIONED",
                   "split_allowed": "NOT_MENTIONED",
                   "second_request_same_case": "NOT_MENTIONED",
                   "temporary_minutes": "",
                   "night_from": "",
                   "night_to": "",
                   "night_channel": ""
                 }]}""");

        var bogus = new RuleCardReader.DocumentInput("XF-01", "City Advisory Council", "DOEL",
                Card.Kind.CIRCULAR, DAY, "Directive", body, null);
        assertTrue(RuleCardReader.validateAndBuild(raw, bogus, List.of(OLD_DOEL)).isEmpty());

        var wrongBank = new RuleCardReader.DocumentInput("BC-C99", "BCB", "DOEL",
                Card.Kind.CIRCULAR, DAY, "Wrong bank", body, null);
        assertTrue(RuleCardReader.validateAndBuild(raw, wrongBank, List.of(OLD_DOEL)).isEmpty());

        var cityIssued = new RuleCardReader.DocumentInput("CN-99", "CITY", "DOEL",
                Card.Kind.NOTICE, DAY, "City notice", body, null);
        assertTrue(RuleCardReader.validateAndBuild(raw, cityIssued, List.of(OLD_DOEL)).isPresent());
    }

    @Test
    void validatesNightChannelTimesAgainstDocument() throws Exception {
        String body = "Between 22:00 and 05:30 all freeze requests must use the NIGHT desk.";
        var doc = new RuleCardReader.DocumentInput("OH-C95", "OHB", "OHB", Card.Kind.CIRCULAR, DAY,
                "Circular 95", body, null);
        JsonNode valid = JSON.readTree("""
                {"replaces_part_only": false,
                 "cards": [{
                   "action": "FREEZE",
                   "required_evidence_mentioned": true,
                   "required_evidence": ["TRACE"],
                   "quote": "Between 22:00 and 05:30 all freeze requests must use the NIGHT desk.",
                   "max_per_request": "",
                   "approval_over": "",
                   "file_required_over": "",
                   "file_type": "NOT_MENTIONED",
                   "split_allowed": "NOT_MENTIONED",
                   "second_request_same_case": "NOT_MENTIONED",
                   "temporary_minutes": "",
                   "night_from": "22:00",
                   "night_to": "05:30",
                   "night_channel": "NIGHT"
                 }]}""");
        var ok = RuleCardReader.validateAndBuild(valid, doc, List.of());
        assertTrue(ok.isPresent());
        assertEquals(new Card.NightChannel(LocalTime.of(22, 0), LocalTime.of(5, 30), "NIGHT", "OH-C95"),
                ok.get().getFirst().nightChannel());

        JsonNode wrongTime = JSON.readTree(valid.toString().replace("22:00", "21:00"));
        assertTrue(RuleCardReader.validateAndBuild(wrongTime, doc, List.of()).isEmpty());
    }
}
