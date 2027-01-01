package com.goldenhour.portal;

import java.util.List;
import java.util.Map;

/** Canonical Byte City bank codes and display names. */
final class Banks {
    static final List<String> CODES = List.of("BCB", "DOEL", "NEON", "OHB", "SKY");

    static final Map<String, String> NAMES = Map.of(
            "BCB", "Byte City Bank",
            "DOEL", "Doel Wallet",
            "NEON", "Neon Bank",
            "OHB", "Old Harbour Bank",
            "SKY", "Skyline Bank"
    );

    private static final Map<String, String> PREFIXES = Map.of(
            "BC-", "BCB",
            "DW-", "DOEL",
            "NB-", "NEON",
            "OH-", "OHB",
            "SK-", "SKY"
    );

    private Banks() {
    }

    static boolean isKnown(String code) {
        return code != null && NAMES.containsKey(code);
    }

    static String name(String code) {
        return code == null ? null : NAMES.get(code);
    }

    static String fromAccount(String accountId) {
        if (accountId == null || accountId.length() < 3) {
            return null;
        }
        return PREFIXES.get(accountId.substring(0, 3));
    }
}
