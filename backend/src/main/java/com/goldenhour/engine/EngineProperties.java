package com.goldenhour.engine;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("engine")
public record EngineProperties(Duration tick, Duration catchUpEvery, Duration unknownDelay) {
}
