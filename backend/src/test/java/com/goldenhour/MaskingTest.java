package com.goldenhour;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;
import org.junit.jupiter.api.Test;

class MaskingTest {
    @Test
    void hidesPhonesCodesAndKeys() {
        for (String secret : List.of("01712345678", "+8801712345678", "01XXX-110234", "০১৭১২৩৪৫৬৭৮",
                "code: 4821", "Bearer abc.def", "\"token\":\"s3cr3t\"", "৪৮২১৯৩")) {
            String masked = MaskingConverter.mask("x " + secret + " y");
            assertFalse(masked.matches("(?s).*(1712|110234|৭১২|4821|abc|s3cr|৪৮২).*"), masked);
        }
    }

    @Test
    void leavesIdsAlone() {
        String line = "run http://localhost:12027|R-1|1 case 12 action row 4 TX-5550001 port 8080";
        assertEquals(line, MaskingConverter.mask(line));
    }
}
