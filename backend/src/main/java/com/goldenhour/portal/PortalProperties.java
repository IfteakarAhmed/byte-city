package com.goldenhour.portal;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Portal settings and seeded users, bound from PORTAL_* environment variables. */
@ConfigurationProperties("portal")
public record PortalProperties(Seed admin, Seed bcb, Seed neon, Integer loginMaxAttempts, Integer loginWindowMinutes,
                               Integer sessionDays) {

    public record Seed(String name, String email, String password) {
        boolean configured() {
            return email != null && !email.isBlank() && password != null && !password.isBlank();
        }
    }

    int maxAttempts() {
        return loginMaxAttempts != null && loginMaxAttempts > 0 ? loginMaxAttempts : 5;
    }

    int windowMinutes() {
        return loginWindowMinutes != null && loginWindowMinutes > 0 ? loginWindowMinutes : 15;
    }

    int sessionLifetimeDays() {
        return sessionDays != null && sessionDays > 0 ? sessionDays : 7;
    }
}
