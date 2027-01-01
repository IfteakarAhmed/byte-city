package com.goldenhour.casework;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** City minutes. Each value is explained in application.yml. */
@ConfigurationProperties("casework")
public record WorkProperties(int freezeTakes, int confirmTakes, int releaseTakes, int askTakes, int spare,
                             int renewBefore, int closeBefore, int lastClose, int watchMinutes) {
}
