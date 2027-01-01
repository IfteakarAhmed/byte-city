package com.goldenhour.city;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.springframework.stereotype.Component;

/**
 * Every endpoint of the city. A 503 did not happen, so it is retried. A 504 or a lost connection is
 * retried only for reads; for anything else the caller gets an uncertain CityException.
 */
@Component
public class CityClient {
    private static final int BUSY_RETRIES = 4;
    private static final int READ_RETRIES = 2;

    private final CityProperties city;
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(3))
            .build();
    // Limits are per run. This is traffic shaping, not case state.
    private final Map<String, RateLimiter> limiters = new ConcurrentHashMap<>();
    private volatile Consumer<String> onBankDown = runId -> {
    };

    public CityClient(CityProperties city) {
        this.city = city;
    }

    public void onBankDown(Consumer<String> listener) {
        this.onBankDown = listener;
    }

    // Documents, outside any run

    public CityData.Documents documents(String issuer, int limit, int offset) {
        return get(null, "/v1/documents" + query(Map.of("issuer", text(issuer),
                "limit", Integer.toString(limit), "offset", Integer.toString(offset))), CityData.Documents.class);
    }

    public byte[] documentFile(String documentId) {
        return send(null, "GET", "/v1/documents/" + segment(documentId) + "/file", null, null);
    }

    // Runs

    public CityData.RunId startRun(String problem, String teamUrl, Integer secondsPerMinute) {
        var body = CityJson.MAPPER.createObjectNode().put("problem", problem).put("team_url", teamUrl);
        if (secondsPerMinute != null) {
            body.put("seconds_per_minute", secondsPerMinute);
        }
        return post(null, "/v1/runs", body, null, CityData.RunId.class);
    }

    public CityData.Stopped stopRun(String runId) {
        return post(runId, run(runId) + "/stop", null, null, CityData.Stopped.class);
    }

    public CityData.Connected connect(String runId, String bank, String token) {
        return post(runId, run(runId) + "/banks/" + segment(bank) + "/connect", Map.of("token", token), null,
                CityData.Connected.class);
    }

    public CityData.Run getRun(String runId) {
        return get(runId, run(runId), CityData.Run.class);
    }

    public CityData.Inbox inbox(String runId, long after) {
        return get(runId, run(runId) + "/inbox?after=" + after, CityData.Inbox.class);
    }

    public CityData.Documents runDocuments(String runId, String issuer, int limit, int offset) {
        return get(runId, run(runId) + "/documents" + query(Map.of("issuer", text(issuer),
                "limit", Integer.toString(limit), "offset", Integer.toString(offset))), CityData.Documents.class);
    }

    // Reading and looking up

    public CityData.Action getAction(String runId, String actionId) {
        return get(runId, run(runId) + "/actions/" + segment(actionId), CityData.Action.class);
    }

    public CityData.Freeze getFreeze(String runId, String freezeId) {
        return get(runId, run(runId) + "/freezes/" + segment(freezeId), CityData.Freeze.class);
    }

    public byte[] file(String runId, String fileId) {
        return send(runId, "GET", run(runId) + "/files/" + segment(fileId), null, null);
    }

    public CityData.Transfer transfer(String runId, String transferId) {
        return get(runId, run(runId) + "/transfers/" + segment(transferId), CityData.Transfer.class);
    }

    public CityData.Account account(String runId, String accountId) {
        return get(runId, run(runId) + "/accounts/" + segment(accountId), CityData.Account.class);
    }

    public CityData.AccountTransfers accountTransfers(String runId, String accountId, OffsetDateTime from,
                                                      OffsetDateTime to) {
        return get(runId, run(runId) + "/accounts/" + segment(accountId) + "/transfers"
                + query(Map.of("from", text(from), "to", text(to))), CityData.AccountTransfers.class);
    }

    // Replies, cases and actions

    public CityData.MessageId reply(String runId, String messageId, String message) {
        return post(runId, run(runId) + "/messages/" + segment(messageId) + "/reply", Map.of("message", message),
                null, CityData.MessageId.class);
    }

    public CityData.CaseId openCase(String runId, List<String> messageIds) {
        return post(runId, run(runId) + "/cases", Map.of("message_ids", messageIds), null, CityData.CaseId.class);
    }

    public CityData.CaseId addMessage(String runId, String caseId, String messageId) {
        return post(runId, run(runId) + "/cases/" + segment(caseId) + "/messages", Map.of("message_id", messageId),
                null, CityData.CaseId.class);
    }

    /** body is a NewAction, or the same JSON read back from the action log. */
    public CityData.Started startAction(String runId, String caseId, String idempotencyKey, Object body) {
        return post(runId, run(runId) + "/cases/" + segment(caseId) + "/actions", body, idempotencyKey,
                CityData.Started.class);
    }

    public CityData.Closed closeCase(String runId, String caseId, String outcome, String messageToCaller,
                                     String reportToBank, List<String> evidence) {
        var body = Map.of("outcome", outcome, "message_to_caller", messageToCaller,
                "report_to_bank", reportToBank, "evidence", evidence);
        return post(runId, run(runId) + "/cases/" + segment(caseId) + "/close", body, null, CityData.Closed.class);
    }

    // Plumbing

    private <T> T get(String runId, String path, Class<T> type) {
        return read(send(runId, "GET", path, null, null), type);
    }

    private <T> T post(String runId, String path, Object body, String idempotencyKey, Class<T> type) {
        return read(send(runId, "POST", path, body, idempotencyKey), type);
    }

    private byte[] send(String runId, String method, String path, Object body, String idempotencyKey) {
        HttpRequest request = request(method, path, body, idempotencyKey);
        int busy = 0;
        int lost = 0;
        while (true) {
            CityException failure;
            try {
                limiters.computeIfAbsent(text(runId), key -> new RateLimiter(city.requestsPerSecond())).acquire();
                HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
                if (response.statusCode() < 300) {
                    return response.body();
                }
                failure = failure(response);
            } catch (IOException e) {
                failure = new CityException(ErrorCode.NO_ANSWER, 0, null);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CityException(ErrorCode.NO_ANSWER, 0, null);
            }
            if (failure.code() == ErrorCode.BANK_UNAVAILABLE && busy < BUSY_RETRIES) {
                onBankDown.accept(runId);
                pause(city.retryDelay().multipliedBy(1L << busy++));
            } else if (failure.code() == ErrorCode.SLOW_DOWN && busy < BUSY_RETRIES) {
                busy++;
                pause(Duration.ofSeconds(1));
            } else if (failure.uncertain() && method.equals("GET") && lost < READ_RETRIES) {
                pause(city.retryDelay().multipliedBy(1L << lost++));
            } else {
                throw failure;
            }
        }
    }

    private HttpRequest request(String method, String path, Object body, String idempotencyKey) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(city.url() + path))
                .timeout(Duration.ofSeconds(5))
                .header("Authorization", "Bearer " + city.key());
        if (idempotencyKey != null) {
            builder.header("Idempotency-Key", idempotencyKey);
        }
        if (body == null) {
            return builder.method(method, HttpRequest.BodyPublishers.noBody()).build();
        }
        try {
            return builder.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofByteArray(CityJson.MAPPER.writeValueAsBytes(body)))
                    .build();
        } catch (IOException e) {
            throw new IllegalStateException("cannot write request body for " + path);
        }
    }

    private static CityException failure(HttpResponse<byte[]> response) {
        int status = response.statusCode();
        String code = null;
        String caseId = null;
        try {
            JsonNode error = CityJson.MAPPER.readTree(response.body());
            code = error.path("error").asText(null);
            caseId = error.path("case_id").asText(null);
        } catch (IOException ignored) {
            // A proxy may answer without JSON; the status still tells us enough.
        }
        ErrorCode known = code != null ? ErrorCode.of(code)
                : status == 503 ? ErrorCode.BANK_UNAVAILABLE
                : status == 504 ? ErrorCode.BANK_TIMEOUT : ErrorCode.OTHER;
        return new CityException(known, status, caseId);
    }

    private static <T> T read(byte[] body, Class<T> type) {
        try {
            return CityJson.MAPPER.readValue(body, type);
        } catch (IOException e) {
            // Jackson's message quotes the body, so it is not kept.
            throw new CityException(ErrorCode.NO_ANSWER, 0, null);
        }
    }

    private static void pause(Duration time) {
        try {
            Thread.sleep(time);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CityException(ErrorCode.NO_ANSWER, 0, null);
        }
    }

    private static String run(String runId) {
        return "/v1/runs/" + segment(runId);
    }

    private static String segment(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString();
    }

    private static String query(Map<String, String> values) {
        StringBuilder out = new StringBuilder();
        values.forEach((name, value) -> {
            if (!value.isEmpty()) {
                out.append(out.isEmpty() ? '?' : '&').append(name).append('=')
                        .append(URLEncoder.encode(value, StandardCharsets.UTF_8));
            }
        });
        return out.toString();
    }
}
