package com.goldenhour.understand;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The model chain. Messages: main model, fallback model, backup. PDFs: PDF model, main model, backup. The first
 * model that is tried gets one retry. Empty when no model could answer; the caller then has its own way on.
 */
@Component
public class LlmClient {
    private static final Logger log = LoggerFactory.getLogger(LlmClient.class);

    private final LlmProperties settings;
    private final LlmStore store;
    private final Provider gemini;
    private final Provider claude;
    private final ModelGate gate = new ModelGate();

    LlmClient(LlmProperties settings, LlmStore store) {
        this.settings = settings;
        this.store = store;
        LlmHttp http = new LlmHttp(settings.timeout());
        this.gemini = new GeminiProvider(http, settings.geminiUrl(), settings.geminiKey());
        this.claude = new ClaudeProvider(http, settings.backupUrl(), settings.backupKey());
    }

    private record Step(Provider provider, String model, LlmProperties.Limit limit) {
    }

    private record Done(boolean answered, Optional<JsonNode> json) {
    }

    public Optional<JsonNode> ask(LlmRequest request, LlmContext context) {
        String hash = hash(request);
        Optional<JsonNode> cached = store.cached(hash).filter(json -> Schemas.fits(json, request.schema()));
        if (cached.isPresent()) {
            return cached;
        }
        boolean pdf = request.purpose() == LlmRequest.Purpose.READ_PDF
                || request.purpose() == LlmRequest.Purpose.READ_RULE && request.pdf() != null;
        String thinking = pdf ? settings.thinkingPdf() : settings.thinkingMessage();
        Instant deadline = request.purpose() == LlmRequest.Purpose.READ_RULE
                ? Instant.now().plus(settings.timeout()) : null;
        boolean triedOnce = false;
        int attempts = 2;
        for (Step step : steps(request.purpose(), pdf)) {
            for (int attempt = 0; attempt < attempts && take(step); attempt++) {
                if (triedOnce && deadline != null && !Instant.now().isBefore(deadline)) {
                    log.warn("stopping {} retries after timeout", request.purpose());
                    return Optional.empty();
                }
                triedOnce = true;
                Done done = call(step, request, thinking, context, hash);
                if (done.answered()) {
                    return done.json();
                }
            }
            attempts = 1;
        }
        log.warn("no model answered a {} request", request.purpose());
        return Optional.empty();
    }

    /** One try with the fallback model alone. Empty when it is not set, has no requests left or does not answer. */
    public Optional<JsonNode> askFallback(LlmRequest request, LlmContext context) {
        String hash = hash(request);
        Optional<JsonNode> cached = store.cached(hash).filter(json -> Schemas.fits(json, request.schema()));
        if (cached.isPresent()) {
            return cached;
        }
        List<Step> fallback = new ArrayList<>();
        add(fallback, new Step(gemini, settings.fallbackModel(), settings.fallbackLimit()), settings.geminiKey());
        return fallback.stream().filter(this::take).findFirst()
                .flatMap(step -> call(step, request, settings.thinkingMessage(), context, hash).json());
    }

    /** answered is false when trying again or trying the next model makes sense. */
    private Done call(Step step, LlmRequest request, String thinking, LlmContext context, String hash) {
        try {
            Provider.Reply reply = step.provider().call(step.model(), request, thinking);
            record(step, context, request, reply.tokensIn(), reply.tokensOut(), true);
            gate.answered(step.model());
            store.cache(hash, step.provider().name(), step.model(), reply.json());
            return new Done(true, Optional.of(reply.json()));
        } catch (Provider.Failed e) {
            log.warn("{} {}: {}", step.provider().name(), step.model(), e.getMessage());
            record(step, context, request, e.tokensIn, e.tokensOut, false);
            switch (e.failure) {
                case DAILY_LIMIT -> {
                    store.usedUp(step.model());
                    gate.rest(step.model());
                }
                // Not retried: the next model has its own limit.
                case RATE_LIMITED, REFUSED -> gate.rest(step.model());
                case TRANSIENT -> gate.failed(step.model());
            }
            return new Done(false, Optional.empty());
        }
    }

    private boolean take(Step step) {
        Integer perMinute = step.limit() == null ? null : step.limit().perMinute();
        return gate.take(step.model(), perMinute)
                && (step.limit() == null || store.takeToday(step.model(), step.limit().perDay()));
    }

    private void record(Step step, LlmContext context, LlmRequest request, int in, int out, boolean ok) {
        store.record(context, request.purpose(), step.provider().name(), step.model(), in, out,
                settings.prices() == null ? null : settings.prices().get(step.model()), ok);
    }

    private List<Step> steps(LlmRequest.Purpose purpose, boolean pdf) {
        List<Step> steps = new ArrayList<>();
        Step main = new Step(gemini, settings.model(), settings.modelLimit());
        if (pdf) {
            add(steps, new Step(gemini, settings.pdfModel(), settings.pdfLimit()), settings.geminiKey());
            add(steps, main, settings.geminiKey());
        } else {
            add(steps, main, settings.geminiKey());
            add(steps, new Step(gemini, settings.fallbackModel(), settings.fallbackLimit()), settings.geminiKey());
        }
        add(steps, new Step(claude, settings.backupModel(), null), settings.backupKey());
        return steps;
    }

    private static void add(List<Step> steps, Step step, String key) {
        boolean configured = key != null && !key.isBlank() && step.model() != null && !step.model().isBlank();
        boolean there = steps.stream().anyMatch(s -> s.model().equals(step.model()));
        if (configured && !there) {
            steps.add(step);
        }
    }

    /** What was asked, not who answers, so that any model's answer is reused. */
    static String hash(LlmRequest request) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String part : List.of(request.purpose().name(), request.system(), request.schema().toString(),
                    request.input())) {
                digest.update(part.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
            }
            if (request.pdf() != null) {
                digest.update(request.pdf());
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("no SHA-256");
        }
    }
}
