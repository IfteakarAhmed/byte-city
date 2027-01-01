package com.goldenhour.understand;

import com.goldenhour.explain.Language;
import java.text.Normalizer;
import java.util.regex.Pattern;

/** Bangla and Latin text made comparable. */
public final class Text {
    private static final Pattern BANGLA_LETTER = pattern("[\\u0985-\\u09B9]");
    private static final Pattern BANGLISH_WORD = pattern("\\b(ami|amar|amake|amader|theke|taka|takar|hoy|hoyeche|hoise|"
            + "ache|ase|nai|nei|koren|korun|korbo|korsi|korechi|dao|den|dien|bhai|vai|apni|apnara|kintu|keu|kivabe|"
            + "kibhabe|geche|gese|niye|nise|pathaisi|pathiyechi|bolse|bollo|hobe|korte|parbo|amr)\\b");

    private Text() {
    }

    /** NFC, and Bangla digits written as 0 to 9. */
    public static String plain(String text) {
        if (text == null) {
            return "";
        }
        char[] chars = Normalizer.normalize(text, Normalizer.Form.NFC).toCharArray();
        for (int i = 0; i < chars.length; i++) {
            if (chars[i] >= '০' && chars[i] <= '৯') {
                chars[i] = (char) ('0' + chars[i] - '০');
            }
        }
        return new String(chars);
    }

    /** The regex is normalised like the text: য়, ড় and ঢ় have two spellings in Unicode. */
    static Pattern pattern(String regex) {
        return Pattern.compile(Normalizer.normalize(regex, Normalizer.Form.NFC),
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    public static Language language(String text) {
        String plain = plain(text);
        if (BANGLA_LETTER.matcher(plain).results().count() > 5) {
            return Language.BANGLA;
        }
        return BANGLISH_WORD.matcher(plain).results().count() >= 2 ? Language.BANGLISH : Language.ENGLISH;
    }
}
