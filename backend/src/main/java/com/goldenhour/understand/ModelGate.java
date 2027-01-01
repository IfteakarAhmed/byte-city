package com.goldenhour.understand;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/** Traffic shaping per model: requests in the last minute, and a short rest after trouble. */
final class ModelGate {
    private static final Duration MINUTE = Duration.ofMinutes(1);
    private static final Duration REST = Duration.ofSeconds(60);
    private static final int FAILURES_BEFORE_REST = 2;

    private final Map<String, Deque<Long>> calls = new HashMap<>();
    private final Map<String, Long> restUntil = new HashMap<>();
    private final Map<String, Integer> failures = new HashMap<>();

    /** False when the model is resting or has no request left this minute. Counts the request otherwise. */
    synchronized boolean take(String model, Integer perMinute) {
        long now = System.nanoTime();
        if (restUntil.containsKey(model) && now - restUntil.get(model) < 0) {
            return false;
        }
        Deque<Long> recent = calls.computeIfAbsent(model, m -> new ArrayDeque<>());
        while (!recent.isEmpty() && now - recent.peek() >= MINUTE.toNanos()) {
            recent.poll();
        }
        if (perMinute != null && recent.size() >= perMinute) {
            return false;
        }
        recent.add(now);
        return true;
    }

    synchronized void answered(String model) {
        failures.remove(model);
    }

    /** A model that keeps failing is left alone, so that callers do not wait for it one after another. */
    synchronized void failed(String model) {
        if (failures.merge(model, 1, Integer::sum) >= FAILURES_BEFORE_REST) {
            rest(model);
        }
    }

    synchronized void rest(String model) {
        restUntil.put(model, System.nanoTime() + REST.toNanos());
    }
}
