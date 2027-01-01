package com.goldenhour.understand;

import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** The models and their free-tier limits. A blank key or model name leaves that step out of the chain. */
@ConfigurationProperties("llm")
public record LlmProperties(String geminiKey, String model, String fallbackModel, String pdfModel, String backupKey,
                            String backupModel, String thinkingMessage, String thinkingPdf, Duration timeout,
                            String geminiUrl, String backupUrl, Limit modelLimit, Limit fallbackLimit, Limit pdfLimit,
                            Map<String, Price> prices) {

    public record Limit(int perMinute, int perDay) {
    }

    /** US dollars per million tokens. */
    public record Price(double input, double output) {
    }

    @Override
    public String toString() {
        return "LlmProperties[model=" + model + ", fallback=" + fallbackModel + ", pdf=" + pdfModel + ", backup="
                + backupModel + "]";
    }
}
