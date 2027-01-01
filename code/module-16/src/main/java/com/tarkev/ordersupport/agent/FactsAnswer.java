package com.tarkev.ordersupport.agent;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The ladder's deterministic rung: an answer written by code from this request's order results, without the model. */
public final class FactsAnswer {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private FactsAnswer() {
    }

    /** One sentence per order this request found, the latest result for each; empty if it found none. */
    public static Optional<String> from(List<String> toolResults) {
        var sentences = new LinkedHashMap<String, String>();
        for (String content : toolResults) {
            JsonNode result = JSON.readTree(content);
            // search_policy also finds things: only a result that names an order is about one
            if (result.path("outcome").asString("").equals("found")) {
                for (JsonNode order : result.has("orders") ? result.path("orders") : List.of(result)) {
                    if (order.has("orderId")) {
                        sentences.put(order.path("orderId").asString(), sentence(order));
                    }
                }
            }
        }
        return sentences.isEmpty() ? Optional.empty() : Optional.of(String.join(" ", sentences.values())
                + " I can't add more right now; a member of the support team will reply if you need anything else.");
    }

    private static String sentence(JsonNode order) {
        String id = order.path("orderId").asString();
        String expected = order.path("expectedDelivery").asString("");
        return switch (order.path("status").asString()) {
            case "PROCESSING" -> "Order " + id + " is being prepared, expected on " + expected + ".";
            case "SHIPPED" -> "Order " + id + " has shipped, expected on " + expected + ".";
            case "DELIVERED" -> "Order " + id + " was delivered on " + order.path("deliveredOn").asString(expected) + ".";
            case "CANCELLED" -> "Order " + id + " was cancelled.";
            default -> "Order " + id + ": " + order.path("status").asString() + ".";
        };
    }
}
