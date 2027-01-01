package com.goldenhour.explain;

import java.util.Map;

/** How banks, accounts and money are written for people. Account ids are shortened everywhere. */
public final class Words {
    private static final Map<String, String> BANKS = Map.of("BCB", "Byte City Bank", "DOEL", "Doel Wallet",
            "NEON", "Neon Bank", "OHB", "Old Harbour Bank", "SKY", "Skyline Bank", "CASH", "cash");

    private Words() {
    }

    public static String bank(String id) {
        return id == null ? "the bank" : BANKS.getOrDefault(id, id);
    }

    public static String tk(long amount) {
        return String.format(java.util.Locale.ENGLISH, "%,d Tk", amount);
    }

    /** NB-123456 becomes NB-…3456. */
    public static String account(String id) {
        if (id == null) {
            return "an account we cannot see";
        }
        if ("CASH".equals(id)) {
            return "cash";
        }
        int dash = id.indexOf('-');
        String digits = id.substring(dash + 1);
        return id.substring(0, dash + 1) + "…" + digits.substring(Math.max(0, digits.length() - 4));
    }

    public static String accountAt(String id, String bank) {
        return "CASH".equals(id) ? "cash" : account(id) + " at " + bank(bank);
    }
}
