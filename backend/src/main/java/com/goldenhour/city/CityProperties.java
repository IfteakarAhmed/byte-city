package com.goldenhour.city;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("city")
public record CityProperties(String url, String key, int requestsPerSecond, Duration retryDelay) {
    public CityProperties {
        if (url == null || url.isBlank() || key == null || key.isBlank()) {
            throw new IllegalStateException("CITY_URL and CITY_KEY must be set");
        }
        url = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    @Override
    public String toString() {
        return "CityProperties[url=" + url + "]";
    }
}
