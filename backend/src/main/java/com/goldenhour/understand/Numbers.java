package com.goldenhour.understand;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Amounts as people write them: "৮৫ হাজার", "85k", "85,000" and "2 lakh 50 hazar" are numbers of Tk. */
public final class Numbers {
    // Not part of an id, a time or a longer number.
    private static final Pattern PART = Text.pattern("(?<![\\d\\-_:.,])(?<!\\d )"
            + "(?<number>\\d+(?:,\\d+)*(?:\\.\\d+)?|(?<![\\p{L}])(?:দেড়|আড়াই|derh|der|arai)(?=\\s))(?![\\d:\\-])"
            + "(?:\\s*(?<unit>k(?![a-z])|thousand|hazaa?r|hajaa?r|হাজার|lakhs?|lacs?|lac|লাখ|লক্ষ|crores?|koti|কোটি|"
            + "hundred|shoto|sho(?![a-z])|শত|শো|শ(?![\\u0980-\\u09FF])))?");
    private static final Pattern MONEY_BEFORE = Text.pattern("(?:৳|\\btk\\.?|\\btaka|\\bbdt|টাকা)\\s*[:=]?\\s*$");
    private static final Pattern MONEY_AFTER = Text.pattern("^\\s*(?:৳|tk\\b|taka|bdt\\b|টাকা|/-)");
    private static final int PHONE_DIGITS = 9;

    private Numbers() {
    }

    /** The amount in a phrase that is known to be one, such as a field a model copied out. Null if there is none. */
    public static Long amount(String phrase) {
        List<Found> found = find(Text.plain(phrase));
        return found.isEmpty() ? null : found.getFirst().value();
    }

    /** Amounts of money in free text. A bare number counts only next to a currency word or with commas. */
    public static List<Long> amounts(String text) {
        String plain = Text.plain(text);
        return find(plain).stream()
                .filter(f -> f.unit() || f.commas() || money(plain, f)).map(Found::value).filter(v -> v > 0).toList();
    }

    private static boolean money(String text, Found f) {
        return MONEY_BEFORE.matcher(text.substring(0, f.start())).find()
                || MONEY_AFTER.matcher(text.substring(f.end())).find();
    }

    private record Found(int start, int end, long value, long lastUnit, boolean unit, boolean commas) {
    }

    /** "2 lakh 50 hazar" is one amount: parts join while their units get smaller. */
    private static List<Found> find(String text) {
        List<Found> found = new ArrayList<>();
        Matcher m = PART.matcher(text);
        int from = 0;
        while (m.find(from)) {
            from = m.end();
            String number = m.group("number");
            String digits = number.replace(",", "");
            long unit = unit(m.group("unit"));
            boolean commas = number.contains(",");
            if (unit == 1 && !commas && digits.length() >= PHONE_DIGITS) {
                continue;
            }
            if (digits.length() > 12) {
                continue;
            }
            long value = base(digits).multiply(BigDecimal.valueOf(unit)).setScale(0, RoundingMode.HALF_UP).longValue();
            Found last = found.isEmpty() ? null : found.getLast();
            if (last != null && unit < last.lastUnit() && text.substring(last.end(), m.start()).isBlank()) {
                found.set(found.size() - 1, new Found(last.start(), m.end(), last.value() + value, unit, true,
                        last.commas()));
            } else {
                found.add(new Found(m.start(), m.end(), value, unit, unit > 1, commas));
            }
        }
        return found;
    }

    private static BigDecimal base(String digits) {
        if (Character.isDigit(digits.charAt(0))) {
            return new BigDecimal(digits);
        }
        boolean one = digits.startsWith("দে") || digits.toLowerCase().startsWith("der");
        return new BigDecimal(one ? "1.5" : "2.5");
    }

    private static long unit(String word) {
        if (word == null) {
            return 1;
        }
        String w = word.toLowerCase();
        if (w.startsWith("la") || w.startsWith("লা") || w.startsWith("লক্")) {
            return 100_000;
        }
        if (w.startsWith("cr") || w.startsWith("ko") || w.startsWith("কো")) {
            return 10_000_000;
        }
        if (w.startsWith("hu") || w.startsWith("sh") || w.startsWith("শ")) {
            return 100;
        }
        return 1_000;
    }
}
