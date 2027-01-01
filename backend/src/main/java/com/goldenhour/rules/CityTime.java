package com.goldenhour.rules;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;

/** Rules speak of the city's own clock. A time read back from the database may come in another offset. */
public final class CityTime {
    private static final ZoneOffset OFFSET = ZoneOffset.ofHours(6);

    private CityTime() {
    }

    public static LocalDate date(OffsetDateTime at) {
        return at.withOffsetSameInstant(OFFSET).toLocalDate();
    }

    public static OffsetDateTime startOf(LocalDate day) {
        return day.atStartOfDay().atOffset(OFFSET);
    }

    public static LocalTime time(OffsetDateTime at) {
        return at.withOffsetSameInstant(OFFSET).toLocalTime();
    }

    public static YearMonth month(OffsetDateTime at) {
        return YearMonth.from(date(at));
    }
}
