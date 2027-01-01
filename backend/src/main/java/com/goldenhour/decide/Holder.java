package com.goldenhour.decide;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;

/**
 * What the bank's records say about an account. customerId is null at a bank that is not connected.
 * samePhoneAs are other accounts with the same registered phone; the number itself never comes here.
 */
public record Holder(String accountId, String bank, String type, String customerId, LocalDate opened,
                     List<Month> months, OffsetDateTime simChangedAt, Set<String> samePhoneAs) {

    public record Month(YearMonth month, long in, long out, int count) {
    }

    boolean simChangedWithin(Duration limit, OffsetDateTime now) {
        return simChangedAt != null && Duration.between(simChangedAt, now).compareTo(limit) <= 0;
    }

    long in(YearMonth month) {
        return months.stream().filter(m -> m.month().equals(month)).mapToLong(Month::in).sum();
    }

    List<Month> before(YearMonth month) {
        return months.stream().filter(m -> m.month().isBefore(month)).toList();
    }
}
