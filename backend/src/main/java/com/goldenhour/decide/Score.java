package com.goldenhour.decide;

import java.util.List;

/** cannotWait: why the money of a Medium holder must be held before any of it leaves. Null when watching is enough. */
public record Score(Level level, int points, List<Signal> signals, List<String> unsure, String cannotWait) {

    boolean has(SignalKind kind) {
        return signals.stream().anyMatch(s -> s.kind() == kind);
    }

    boolean bystander() {
        return level == Level.LOW && signals.stream().anyMatch(s -> s.kind().protects());
    }
}
