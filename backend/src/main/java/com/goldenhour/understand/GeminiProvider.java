package com.goldenhour.understand;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.goldenhour.city.CityJson;
import java.util.Base64;
import java.util.Map;

/** The Gemini Interactions API. store=false: a customer's words are not kept there. */
final class GeminiProvider implements Provider {
    private static final String API_REVISION = "2026-05-20";

    private final LlmHttp http;
    private final String url;
    private final String key;

    GeminiProvider(LlmHttp http, String url, String key) {
        this.http = http;
        this.url = url;
        this.key = key;
    }

    @Override
    public String name() {
        return "GEMINI";
    }

    @Override
    public Reply call(String model, LlmRequest request, String thinking) throws Failed {
        JsonNode answer = http.post(url + "/v1beta/interactions",
                Map.of("x-goog-api-key", key, "Api-Revision", API_REVISION), body(model, request, thinking));
        JsonNode usage = answer.path("usage");
        int in = usage.path("total_input_tokens").asInt();
        int out = usage.path("total_output_tokens").asInt() + usage.path("total_thought_tokens").asInt();
        if (!answer.path("status").asText().equals("completed")) {
            throw new Failed(Failure.TRANSIENT, "status " + answer.path("status").asText(), in, out);
        }
        StringBuilder text = new StringBuilder();
        answer.path("steps").forEach(step -> {
            if (step.path("type").asText().equals("model_output")) {
                step.path("content").forEach(part -> text.append(part.path("text").asText("")));
            }
        });
        return new Reply(Schemas.parse(text.toString(), request.schema(), in, out), in, out);
    }

    private static ObjectNode body(String model, LlmRequest request, String thinking) {
        ObjectNode body = CityJson.MAPPER.createObjectNode().put("model", model).put("store", false)
                .put("system_instruction", request.system());
        ArrayNode input = body.putArray("input");
        if (request.pdf() != null) {
            input.addObject().put("type", "document").put("mime_type", "application/pdf")
                    .put("data", Base64.getEncoder().encodeToString(request.pdf()));
        }
        input.addObject().put("type", "text").put("text", request.input());
        body.putObject("response_format").put("type", "text").put("mime_type", "application/json")
                .set("schema", request.schema());
        body.putObject("generation_config").put("thinking_level", thinking);
        return body;
    }
}
