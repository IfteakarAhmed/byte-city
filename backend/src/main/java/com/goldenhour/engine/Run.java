package com.goldenhour.engine;

import java.time.Duration;
import java.time.OffsetDateTime;

public record Run(String runKey, String runId, int generation, String status, OffsetDateTime endsAt,
                  Integer secondsPerMinute, OffsetDateTime cityAnchor, OffsetDateTime realAnchor) {

    public boolean ended() {
        return status.equals("ENDED");
    }

    /** City time at the given real time, or null while the clock has not started. */
    public OffsetDateTime cityTime(OffsetDateTime real) {
        if (cityAnchor == null || secondsPerMinute == null) {
            return null;
        }
        long elapsed = Duration.between(realAnchor, real).toMillis();
        return cityAnchor.plus(Duration.ofMillis(elapsed * 60 / secondsPerMinute));
    }

    public OffsetDateTime cityNow() {
        return cityTime(OffsetDateTime.now());
    }
}
