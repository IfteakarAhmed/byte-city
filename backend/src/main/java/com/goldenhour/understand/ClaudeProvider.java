package com.goldenhour.understand;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.goldenhour.city.CityJson;
import java.util.Base64;
import java.util.Map;

/** The Anthropic Messages API, our backup. */
final class ClaudeProvider implements Provider {
    private static final String API_VERSION = "2026-10-21";
    private static final int MOST_TOKENS = 8000;

    private final LlmHttp http;
    private final String url;
    private final String key;

    ClaudeProvider(LlmHttp http, String url, String key) {
        this.http = http;
        this.url = url;
        this.key = key;
    }

    @Override
    public String name() {
        return "ANTHROPIC";
    }

    @Override
    public Reply call(String model, LlmRequest request, String thinking) throws Failed {
        JsonNode answer = http.post(url + "/v1/messages",
                Map.of("x-api-key", key, "anthropic-version", API_VERSION), body(model, request, thinking));
        JsonNode usage = answer.path("usage");
        int in = usage.path("input_tokens").asInt() + usage.path("cache_read_input_tokens").asInt()
                + usage.path("cache_creation_input_tokens").asInt();
        int out = usage.path("output_tokens").asInt();
        String stop = answer.path("stop_reason").asText();
        if (!stop.equals("end_turn")) {
            throw new Failed(stop.equals("refusal") ? Failure.REFUSED : Failure.TRANSIENT, "stopped: " + stop, in, out);
        }
        StringBuilder text = new StringBuilder();
        answer.path("content").forEach(part -> {
            if (part.path("type").asText().equals("text")) {
                text.append(part.path("text").asText(""));
            }
        });
        return new Reply(Schemas.parse(text.toString(), request.schema(), in, out), in, out);
    }

    private static ObjectNode body(String model, LlmRequest request, String thinking) {
        ObjectNode body = CityJson.MAPPER.createObjectNode().put("model", model).put("max_tokens", MOST_TOKENS)
                .put("system", request.system());
        ArrayNode content = body.putArray("messages").addObject().put("role", "user").putArray("content");
        if (request.pdf() != null) {
            content.addObject().put("type", "document").putObject("source").put("type", "base64")
                    .put("media_type", "application/pdf").put("data", Base64.getEncoder().encodeToString(request.pdf()));
        }
        content.addObject().put("type", "text").put("text", request.input());
        // This API has no "minimal".
        ObjectNode output = body.putObject("output_config").put("effort", thinking.equals("minimal") ? "low" : thinking);
        output.putObject("format").put("type", "json_schema").set("schema", request.schema());
        return body;
    }
}
