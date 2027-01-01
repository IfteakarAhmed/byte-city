package com.goldenhour;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;

/** Just enough of the city for the reliability tests. All data here is made up. */
class FakeCity implements AutoCloseable {
    static final ObjectMapper JSON = new ObjectMapper();

    /** What to do with the next action request. */
    enum Next {BUSY_503, TIMEOUT_BUT_DONE, TIMEOUT_NOT_DONE, HANG_BUT_DONE, HANG_NOT_DONE}

    record Post(String runId, String key, JsonNode body) {
    }

    record Act(String id, String caseId, String runId, String type, OffsetDateTime startedAt) {
    }

    final Queue<Next> script = new ConcurrentLinkedQueue<>();
    final List<Post> posts = new ArrayList<>();
    final List<String> connects = new ArrayList<>();
    final Map<String, Act> actions = new LinkedHashMap<>();
    final Map<String, List<JsonNode>> inbox = new LinkedHashMap<>();
    /** What a look-up answers, by the end of its path, such as "transfers/TX-1". */
    final Map<String, JsonNode> records = new LinkedHashMap<>();
    final Map<String, byte[]> files = new LinkedHashMap<>();
    final List<JsonNode> replies = new ArrayList<>();
    final List<JsonNode> closings = new ArrayList<>();
    private final Map<String, String> keys = new LinkedHashMap<>();
    private final Map<String, String> caseRuns = new LinkedHashMap<>();
    private final HttpServer server;
    volatile OffsetDateTime cityTime = OffsetDateTime.parse("2027-01-01T23:00:00+06:00");

    FakeCity() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", this::handle);
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    synchronized List<Post> posts() {
        return new ArrayList<>(posts);
    }

    synchronized List<Act> actions() {
        return new ArrayList<>(actions.values());
    }

    synchronized List<String> connects() {
        return new ArrayList<>(connects);
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!"Bearer test-key".equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                error(exchange, 401, "WRONG_KEY");
                return;
            }
            String[] path = exchange.getRequestURI().getPath().split("/");
            // "", v1, runs, {run}, ...
            String runId = path[3];
            String what = path.length > 4 ? path[4] : "";
            JsonNode body = exchange.getRequestMethod().equals("POST")
                    ? JSON.readTree(exchange.getRequestBody().readAllBytes()) : null;
            String record = String.join("/", java.util.Arrays.copyOfRange(path, Math.min(4, path.length), path.length));
            if (files.containsKey(record)) {
                byte[] bytes = files.get(record);
                exchange.getResponseHeaders().add("Content-Type", "application/pdf");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
                return;
            }
            if (records.containsKey(record)) {
                answer(exchange, 200, records.get(record));
                return;
            }
            switch (what) {
                case "messages" -> {
                    synchronized (this) {
                        replies.add(body);
                    }
                    answer(exchange, 200, JSON.createObjectNode().put("message_id", path[5]));
                }
                case "" -> answer(exchange, 200, run(runId));
                case "banks" -> connect(exchange, runId, path[5]);
                case "inbox" -> answer(exchange, 200, inbox(runId, exchange.getRequestURI().getQuery()));
                case "actions" -> action(exchange, path[5]);
                case "accounts" -> answer(exchange, 200, JSON.createObjectNode()
                        .put("account_id", path[5]).put("view", "FULL").set("freezes", JSON.createArrayNode()));
                case "cases" -> {
                    if (path.length == 5) {
                        openCase(exchange, runId);
                    } else if (path[6].equals("close")) {
                        synchronized (this) {
                            closings.add(body);
                        }
                        answer(exchange, 200, JSON.createObjectNode().put("case_id", path[5])
                                .put("outcome", body.path("outcome").asText()));
                    } else {
                        startAction(exchange, runId, path[5], body);
                    }
                }
                default -> error(exchange, 404, "RUN_NOT_FOUND");
            }
        }
    }

    private synchronized ObjectNode run(String runId) {
        ObjectNode run = JSON.createObjectNode().put("run_id", runId).put("status", "RUNNING")
                .put("at", cityTime.toString());
        ArrayNode cases = run.putArray("cases");
        caseRuns.forEach((caseId, owner) -> {
            if (owner.equals(runId)) {
                ArrayNode ids = cases.addObject().put("case_id", caseId).putArray("action_ids");
                actions.values().stream().filter(a -> a.caseId().equals(caseId)).forEach(a -> ids.add(a.id()));
            }
        });
        return run;
    }

    private void connect(HttpExchange exchange, String runId, String bank) throws IOException {
        synchronized (this) {
            connects.add(runId + ":" + bank);
        }
        answer(exchange, 200, JSON.createObjectNode().put("bank", bank).put("connected", true));
    }

    private synchronized ObjectNode inbox(String runId, String query) {
        long after = Long.parseLong(query.substring("after=".length()));
        ObjectNode out = JSON.createObjectNode();
        ArrayNode events = out.putArray("events");
        inbox.getOrDefault(runId, List.of()).stream().filter(e -> e.path("n").asLong() > after)
                .forEach(events::add);
        return out;
    }

    private void action(HttpExchange exchange, String id) throws IOException {
        Act act;
        synchronized (this) {
            act = actions.get(id);
        }
        if (act == null) {
            error(exchange, 404, "ACTION_NOT_FOUND");
            return;
        }
        answer(exchange, 200, JSON.createObjectNode().put("action_id", act.id()).put("case_id", act.caseId())
                .put("type", act.type()).put("started_at", act.startedAt().toString())
                .put("ready_at", act.startedAt().plusMinutes(6).toString()).putNull("result"));
    }

    private void openCase(HttpExchange exchange, String runId) throws IOException {
        String id;
        synchronized (this) {
            id = "K-" + (caseRuns.size() + 1);
            caseRuns.put(id, runId);
        }
        answer(exchange, 201, JSON.createObjectNode().put("case_id", id));
    }

    private void startAction(HttpExchange exchange, String runId, String caseId, JsonNode body)
            throws IOException {
        String key = exchange.getRequestHeaders().getFirst("Idempotency-Key");
        Next next = script.poll();
        String id = null;
        synchronized (this) {
            posts.add(new Post(runId, key, body));
            if (next == null || next == Next.TIMEOUT_BUT_DONE || next == Next.HANG_BUT_DONE) {
                id = keys.computeIfAbsent(key, k -> {
                    String created = "A-" + (actions.size() + 1);
                    actions.put(created, new Act(created, caseId, runId, body.path("type").asText(), cityTime));
                    return created;
                });
            }
        }
        if (next == Next.BUSY_503) {
            error(exchange, 503, "BANK_UNAVAILABLE");
        } else if (next == Next.TIMEOUT_BUT_DONE || next == Next.TIMEOUT_NOT_DONE) {
            error(exchange, 504, "BANK_TIMEOUT");
        } else if (next == Next.HANG_BUT_DONE || next == Next.HANG_NOT_DONE) {
            hang();
        } else {
            answer(exchange, 202, JSON.createObjectNode().put("action_id", id)
                    .put("ready_at", cityTime.plusMinutes(6).toString()));
        }
    }

    private static void hang() {
        try {
            Thread.sleep(20_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void error(HttpExchange exchange, int status, String code) throws IOException {
        answer(exchange, status, JSON.createObjectNode().put("error", code).put("message", "test"));
    }

    private static void answer(HttpExchange exchange, int status, JsonNode body) throws IOException {
        byte[] bytes = JSON.writeValueAsBytes(body);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
