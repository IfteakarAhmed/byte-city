package com.goldenhour.decide;

import java.util.List;

public record Score(Level level, int points, List<Signal> signals, List<String> unsure) {

    boolean has(SignalKind kind) {
        return signals.stream().anyMatch(s -> s.kind() == kind);
    }

    boolean bystander() {
        return level == Level.LOW && signals.stream().anyMatch(s -> s.kind().protects());
    }
}
