package com.goldenhour;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.pattern.CompositeConverter;
import java.util.regex.Pattern;

/** A safety net under the rule "log ids only": hides phones, one-time codes and keys. */
public class MaskingConverter extends CompositeConverter<ILoggingEvent> {
    // Western or Bangla digit
    private static final String D = "[0-9\\u09E6-\\u09EF]";

    private static final Pattern BEARER = Pattern.compile("(?i)bearer\\s+\\S+");
    private static final Pattern SECRET_FIELD =
            Pattern.compile("(?i)(\"?\\b(?:token|key|password|code|otp|pin)\\b\"?\\s*[:=]\\s*\"?)[^\\s\",}]+");
    private static final Pattern PHONE = Pattern.compile(
            "(?<!" + D + ")(?:\\+?(?:88|৮৮)[- ]?)?(?:0|০)(?:1|১)(?:[- ]?(?:" + D + "|[Xx*])){9}(?!" + D + ")");
    private static final Pattern BARE_CODE = Pattern.compile("(?<![\\w\\-.:])" + D + "{6}(?![\\w\\-.:])");

    public static String mask(String text) {
        String out = BEARER.matcher(text).replaceAll("Bearer ***");
        out = SECRET_FIELD.matcher(out).replaceAll("$1***");
        out = PHONE.matcher(out).replaceAll("***phone***");
        out = BARE_CODE.matcher(out).replaceAll("***");
        String cityKey = System.getenv("CITY_KEY");
        return cityKey == null || cityKey.isBlank() ? out : out.replace(cityKey, "***");
    }

    @Override
    protected String transform(ILoggingEvent event, String in) {
        return mask(in);
    }
}
