package com.goldenhour.understand;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.goldenhour.city.CityJson;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.StreamSupport;

/**
 * Strict JSON schemas: every field is required and nothing else is allowed. "Not said" is an empty string, so
 * both APIs accept the same schema. The answer is checked again here before anyone uses it.
 */
final class Schemas {
    private static final Pattern FENCE = Pattern.compile("^\\s*```(?:json)?\\s*|\\s*```\\s*$");

    private Schemas() {
    }

    static ObjectNode text(String description) {
        return type("string").put("description", description);
    }

    static ObjectNode yesNo(String description) {
        return type("boolean").put("description", description);
    }

    static ObjectNode oneOf(Enum<?>[] values, String description) {
        ObjectNode node = text(description);
        ArrayNode allowed = node.putArray("enum");
        for (Enum<?> value : values) {
            allowed.add(value.name());
        }
        return node;
    }

    static ObjectNode list(ObjectNode items) {
        ObjectNode node = type("array");
        node.set("items", items);
        return node;
    }

    /** The map must keep its order: it is part of the cache key. */
    static ObjectNode object(Map<String, ObjectNode> fields) {
        ObjectNode node = type("object").put("additionalProperties", false);
        ObjectNode properties = node.putObject("properties");
        ArrayNode required = node.putArray("required");
        fields.forEach((name, schema) -> {
            properties.set(name, schema);
            required.add(name);
        });
        return node;
    }

    private static ObjectNode type(String type) {
        return CityJson.MAPPER.createObjectNode().put("type", type);
    }

    static JsonNode parse(String answer, JsonNode schema, int tokensIn, int tokensOut) throws Provider.Failed {
        JsonNode json;
        try {
            json = LlmHttp.tree(FENCE.matcher(answer).replaceAll(""));
        } catch (Provider.Failed e) {
            throw new Provider.Failed(Provider.Failure.TRANSIENT, "answer is not JSON", tokensIn, tokensOut);
        }
        if (!fits(json, schema)) {
            throw new Provider.Failed(Provider.Failure.TRANSIENT, "answer does not fit the schema", tokensIn, tokensOut);
        }
        return json;
    }

    static boolean fits(JsonNode value, JsonNode schema) {
        return switch (schema.path("type").asText()) {
            case "string" -> value.isTextual() && (!schema.has("enum")
                    || StreamSupport.stream(schema.path("enum").spliterator(), false).anyMatch(value::equals));
            case "boolean" -> value.isBoolean();
            case "array" -> value.isArray() && value.valueStream().allMatch(v -> fits(v, schema.path("items")));
            default -> value.isObject() && schema.path("properties").properties().stream()
                    .allMatch(field -> value.has(field.getKey()) && fits(value.get(field.getKey()), field.getValue()));
        };
    }
}
