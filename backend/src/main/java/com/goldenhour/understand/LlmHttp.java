package com.goldenhour.understand;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.goldenhour.city.CityJson;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

/** One POST with a limit on the whole exchange, and failures sorted into what to do next. */
final class LlmHttp {
    // Neither API has a code for it, so the quota's name in the body is all there is.
    private static final Pattern DAILY = Pattern.compile("(?i)per[ _-]?day|\\bdaily\\b|PerDay");

    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(3)).build();
    private final Duration timeout;

    LlmHttp(Duration timeout) {
        this.timeout = timeout;
    }

    JsonNode post(String url, Map<String, String> headers, JsonNode body) throws Provider.Failed {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url)).timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        headers.forEach(request::header);
        HttpResponse<String> response = send(request.build());
        int status = response.statusCode();
        if (status == 429) {
            Provider.Failure failure = DAILY.matcher(response.body()).find()
                    ? Provider.Failure.DAILY_LIMIT : Provider.Failure.RATE_LIMITED;
            throw new Provider.Failed(failure, "status 429");
        }
        if (status >= 300) {
            boolean transientStatus = status == 408 || status >= 500;
            throw new Provider.Failed(transientStatus ? Provider.Failure.TRANSIENT : Provider.Failure.REFUSED,
                    "status " + status);
        }
        return tree(response.body());
    }

    private HttpResponse<String> send(HttpRequest request) throws Provider.Failed {
        var answer = http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        try {
            return answer.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            answer.cancel(true);
            throw new Provider.Failed(Provider.Failure.TRANSIENT, "timeout");
        } catch (ExecutionException e) {
            throw new Provider.Failed(Provider.Failure.TRANSIENT, "no answer: " + e.getCause().getClass().getSimpleName());
        } catch (InterruptedException e) {
            answer.cancel(true);
            Thread.currentThread().interrupt();
            throw new Provider.Failed(Provider.Failure.TRANSIENT, "interrupted");
        }
    }

    static JsonNode tree(String json) throws Provider.Failed {
        try {
            return CityJson.MAPPER.readTree(json);
        } catch (JsonProcessingException e) {
            throw new Provider.Failed(Provider.Failure.TRANSIENT, "not JSON");
        }
    }
}
