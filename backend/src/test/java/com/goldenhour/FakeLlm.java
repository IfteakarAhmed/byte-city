package com.goldenhour;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.function.BiFunction;

/** Both model APIs on one local port. No test calls a real one. */
class FakeLlm implements AutoCloseable {
    private static final ObjectMapper JSON = new ObjectMapper();

    /** status 200 carries the model's answer as text; anything else is an error body. */
    record Answer(int status, String text) {
        static Answer of(String json) {
            return new Answer(200, json);
        }

        static final Answer DOWN = new Answer(500, "{}");
    }

    record Call(String model, JsonNode body) {
    }

    final List<Call> calls = new CopyOnWriteArrayList<>();
    /** Given the model and the whole request, what to answer. */
    volatile BiFunction<String, String, Answer> script = (model, request) -> Answer.DOWN;
    private final HttpServer server;

    FakeLlm() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", this::handle);
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    List<String> models() {
        return calls.stream().map(Call::model).toList();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            JsonNode body = JSON.readTree(exchange.getRequestBody().readAllBytes());
            String model = body.path("model").asText();
            calls.add(new Call(model, body));
            Answer answer = script.apply(model, body.toString());
            byte[] out = JSON.writeValueAsBytes(answer.status() != 200 ? JSON.readTree(answer.text())
                    : exchange.getRequestURI().getPath().endsWith("/interactions") ? gemini(answer.text())
                    : claude(answer.text()));
            exchange.sendResponseHeaders(answer.status(), out.length);
            exchange.getResponseBody().write(out);
        }
    }

    private static ObjectNode gemini(String text) {
        ObjectNode out = JSON.createObjectNode().put("status", "completed");
        out.putArray("steps").addObject().put("type", "model_output").putArray("content").addObject()
                .put("type", "text").put("text", text);
        out.putObject("usage").put("total_input_tokens", 1000).put("total_output_tokens", 100)
                .put("total_thought_tokens", 100);
        return out;
    }

    private static ObjectNode claude(String text) {
        ObjectNode out = JSON.createObjectNode().put("stop_reason", "end_turn");
        out.putArray("content").addObject().put("type", "text").put("text", text);
        out.putObject("usage").put("input_tokens", 1000).put("output_tokens", 100);
        return out;
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
