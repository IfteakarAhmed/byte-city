package com.goldenhour.casework;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.goldenhour.city.CityData;
import com.goldenhour.trace.Theft;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Finding the payment a caller means. All data is invented. */
class FinderTest {
    private static final OffsetDateTime NIGHT = OffsetDateTime.parse("2027-03-01T22:00:00+06:00");

    private static CityData.AccountTransfer sent(String ref, int minute, long amount, String to) {
        return new CityData.AccountTransfer(ref, NIGHT.plusMinutes(minute), "OUT", amount, "NEON", to, "", false);
    }

    private final List<CityData.AccountTransfer> records = List.of(sent("TX-1", 0, 500, "CD-2222"),
            sent("TX-2", 5, 3000, "EF-3333"), sent("TX-3", 10, 2000, "EF-3333"), sent("TX-4", 20, 500, "GH-4444"));

    @Test
    void picksOnlyWhatTheRecordsPointAt() {
        assertEquals(List.of("TX-2"), TransferFinder.pick(records, 3000L, "", null));
        assertEquals(List.of("TX-2", "TX-3"), TransferFinder.pick(records, 5000L, "", null));
        assertEquals(List.of("TX-2"), TransferFinder.pick(records, 3100L, "", null));
        assertEquals(List.of("TX-4"), TransferFinder.pick(records, 500L, "", NIGHT.plusMinutes(19)));
        assertEquals(List.of(), TransferFinder.pick(records, 500L, "", null));
        assertEquals(List.of(), TransferFinder.pick(records, 9999L, "", null));
    }

    @Test
    void paymentsMadeInTheSameBurstToNewReceiversAreTheSameTheft() {
        var known = List.of(new Theft("TX-10", NIGHT, 5000, "AB-1111", "CD-2222", "NEON"));
        var history = List.of(sent("TX-9", -600, 100, "SH-0001"), sent("TX-8", -2, 100, "SH-0001"),
                sent("TX-10", 0, 5000, "CD-2222"), sent("TX-11", 1, 6000, "EF-3333"), sent("TX-12", 2, 4000, "GH-4444"),
                sent("TX-13", 3, 90, "IJ-5555"), sent("TX-14", 90, 5000, "KL-6666"));

        assertEquals(List.of("TX-11", "TX-12"), TransferFinder.pickOthers(history, known, 15000L, false));
        assertEquals(List.of("TX-11", "TX-12"), TransferFinder.pickOthers(history, known, 5000L, true));
        assertEquals(List.of("TX-12"), TransferFinder.pickOthers(history, known, 9100L, false));
    }

    @Test
    void aTimeWithoutAmOrPmIsTheLatestSuchTimeBeforeTheMessage() {
        assertEquals(NIGHT.minusMinutes(30), TransferFinder.at("9:30", NIGHT));
        assertEquals(NIGHT.minusDays(1).withHour(23), TransferFinder.at("23:00", NIGHT));
    }

    @Test
    void oneSharedNameIsTheSamePerson() {
        assertTrue(ReleaseWork.samePerson("Tuli", "Mst Tuli Khatun"));
        assertFalse(ReleaseWork.samePerson("Md Rakib", "Md Sohel"));
        assertTrue(ReleaseWork.samePerson("Anyone", null));
    }
}
