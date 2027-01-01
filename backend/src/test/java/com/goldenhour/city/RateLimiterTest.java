package com.goldenhour.city;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RateLimiterTest {
    @Test
    void theNinthCallWaitsForTheNextSecond() throws InterruptedException {
        RateLimiter limiter = new RateLimiter(8);
        long start = System.nanoTime();
        for (int i = 0; i < 8; i++) {
            limiter.acquire();
        }
        assertTrue(System.nanoTime() - start < 500_000_000L);
        limiter.acquire();
        assertTrue(System.nanoTime() - start >= 1_000_000_000L);
    }
}
