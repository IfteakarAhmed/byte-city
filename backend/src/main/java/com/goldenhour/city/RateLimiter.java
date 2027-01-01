package com.goldenhour.city;

import java.util.ArrayDeque;
import java.util.Deque;

/** At most `limit` calls in any one second. */
final class RateLimiter {
    private static final long WINDOW = 1_000_000_000L;
    private final int limit;
    private final Deque<Long> sent = new ArrayDeque<>();

    RateLimiter(int limit) {
        this.limit = limit;
    }

    void acquire() throws InterruptedException {
        long wait;
        while ((wait = tryAcquire()) > 0) {
            Thread.sleep(wait / 1_000_000 + 1);
        }
    }

    private synchronized long tryAcquire() {
        long now = System.nanoTime();
        while (!sent.isEmpty() && now - sent.peekFirst() >= WINDOW) {
            sent.pollFirst();
        }
        if (sent.size() < limit) {
            sent.addLast(now);
            return 0;
        }
        return WINDOW - (now - sent.peekFirst());
    }
}
