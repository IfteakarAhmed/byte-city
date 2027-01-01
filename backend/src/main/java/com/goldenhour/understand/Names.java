package com.goldenhour.understand;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Compares names that were written in Bangla or spelled by ear. */
public final class Names {
    private static final int SHORTEST_WITH_A_SLIP = 4;

    private Names() {
    }

    /** At least two words of the name agree, and every word of the shorter one. One word fits too many people. */
    public static boolean alike(String said, String record) {
        List<String> shorter = words(said);
        List<String> longer = words(record);
        if (shorter.size() > longer.size()) {
            List<String> swap = shorter;
            shorter = longer;
            longer = swap;
        }
        if (shorter.size() < 2) {
            return false;
        }
        List<String> left = new ArrayList<>(longer);
        for (String word : shorter) {
            String match = left.stream().filter(other -> sameSound(word, other)).findFirst().orElse(null);
            if (match == null) {
                return false;
            }
            left.remove(match);
        }
        return true;
    }

    /** One letter may differ, but not the first or the last: a last vowel can make it another person's name. */
    private static boolean sameSound(String a, String b) {
        if (a.equals(b)) {
            return true;
        }
        return Math.min(a.length(), b.length()) >= SHORTEST_WITH_A_SLIP && a.charAt(0) == b.charAt(0)
                && a.charAt(a.length() - 1) == b.charAt(b.length() - 1) && oneSlip(a, b);
    }

    private static boolean oneSlip(String a, String b) {
        int start = 0;
        while (start < Math.min(a.length(), b.length()) && a.charAt(start) == b.charAt(start)) {
            start++;
        }
        int end = 0;
        while (end < Math.min(a.length(), b.length()) - start
                && a.charAt(a.length() - 1 - end) == b.charAt(b.length() - 1 - end)) {
            end++;
        }
        return Math.max(a.length(), b.length()) - start - end <= 1;
    }

    private static List<String> words(String name) {
        return name == null ? List.of() : Arrays.stream(name.toLowerCase(Locale.ROOT).split("[^a-z]+"))
                .map(Names::sound).filter(w -> w.length() > 1).toList();
    }

    /** The same Bangla letter is written in several ways in Latin letters. */
    private static String sound(String word) {
        return word.replace("ph", "f").replaceAll("(?<=[bcdgjkst])h", "").replace('v', 'b').replace('z', 'j')
                .replace('q', 'k').replace('w', 'u').replace("oo", "u").replace('o', 'a').replaceAll("[ey]", "i")
                .replaceAll("(.)\\1+", "$1");
    }
}
