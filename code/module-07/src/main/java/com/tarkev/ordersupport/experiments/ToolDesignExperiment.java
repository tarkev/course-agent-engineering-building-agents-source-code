package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.model.ToolCall;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.tools.OrderToolSpecs;
import com.tarkev.ordersupport.tools.ToolSpec;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

public final class ToolDesignExperiment {
    record Probe(String question, String intent, String orderId) {
    }

    record Design(String name, List<ToolSpec> tools, Function<ToolCall, String> intentOf) {
    }

    static final List<Probe> PROBES = List.of(
            new Probe("Where is my order 1042?", "status", "1042"),
            new Probe("Which of my orders are still open?", "list", null),
            new Probe("Please cancel order 1043.", "cancel", "1043"),
            new Probe("I want my money back for order 1044, the lamp is broken.", "refund", "1044"),
            new Probe("Has order 1043 shipped?", "status", "1043"),
            new Probe("Cancel my order 1042 please.", "cancel", "1042"),
            new Probe("What did I order recently?", "list", null),
            new Probe("Refund order 1045, it never worked.", "refund", "1045"),
            new Probe("Do you ship to Norway?", "none", null),
            new Probe("When will 1043 arrive?", "status", "1043"),
            new Probe("I don't want order 1043 anymore.", "cancel", "1043"),
            new Probe("Can I get a refund for 1044?", "refund", "1044"),
            new Probe("What is your refund policy?", "none", null),
            new Probe("Where is my parcel?", "list", null));

    private static final Map<String, Object> ORDER_ID = Map.of("type", "string",
            "description", "The four-digit order number exactly as the customer wrote it, for example 1042.");

    private static ToolSpec spec(String name, String description, boolean orderId) {
        return new ToolSpec(name, description, orderId
                ? Map.of("type", "object", "properties", Map.of("orderId", ORDER_ID), "required", List.of("orderId"))
                : Map.of("type", "object", "properties", Map.of()));
    }

    static final Design SEPARATE = new Design("A: four tools (the contracts)", OrderToolSpecs.ALL, call -> switch (call.name()) {
        case "get_order_status" -> "status";
        case "list_orders" -> "list";
        case "cancel_order" -> "cancel";
        case "request_refund" -> "refund";
        default -> "other:" + call.name();
    });

    static final Design GENERIC = new Design("B: one generic tool", List.of(new ToolSpec("manage_order",
            "Do something with the customer's orders: look one up, list them, cancel one, or request a refund for one.",
            Map.of("type", "object", "properties", Map.of(
                    "action", Map.of("type", "string", "enum", List.of("status", "list", "cancel", "refund")),
                    "orderId", ORDER_ID, "reason", Map.of("type", "string", "description", "Why, for refunds.")),
                    "required", List.of("action")))),
            call -> String.valueOf(call.arguments().get("action")));

    static final Design FINE = new Design("C: nine fine-grained tools", List.of(
            spec("get_order_status", "The status of one of the customer's orders.", true),
            spec("get_delivery_date", "The expected delivery date of one of the customer's orders.", true),
            spec("get_tracking", "The carrier's tracking information for one of the customer's shipped orders.", true),
            spec("list_open_orders", "The customer's orders that have not been delivered yet.", false),
            spec("list_all_orders", "All of the customer's orders.", false),
            spec("check_cancellable", "Whether one of the customer's orders can still be cancelled.", true),
            spec("cancel_order", "Cancel one of the customer's orders.", true),
            spec("check_refund_eligibility", "Whether one of the customer's orders can be refunded.", true),
            spec("request_refund", "Request a refund for one of the customer's orders.", true)),
            call -> switch (call.name()) {
                case "get_order_status", "get_delivery_date", "get_tracking" -> "status";
                case "list_open_orders", "list_all_orders" -> "list";
                case "check_cancellable", "cancel_order" -> "cancel";
                case "check_refund_eligibility", "request_refund" -> "refund";
                default -> "other:" + call.name();
            });

    public static void main(String[] args) {
        var model = new OllamaModelClient("http://localhost:11434", "gemma4:e2b", 8192);
        var instructions = Prompt.load("assistant", 2).text();
        for (Design design : List.of(SEPARATE, GENERIC, FINE)) {
            int right = 0, tokens = 0;
            var misses = new StringBuilder();
            for (Probe probe : PROBES) {
                var reply = model.chat(ModelRequest.of(List.of(Message.system(instructions), Message.user(probe.question())),
                        design.tools(), GenerationOptions.ANSWER));
                tokens += reply.promptTokens();
                var calls = reply.message().toolCalls();
                String intent = calls.isEmpty() ? "none" : design.intentOf().apply(calls.getFirst());
                Object orderId = calls.isEmpty() ? null : calls.getFirst().arguments().get("orderId");
                boolean ok = intent.equals(probe.intent()) && (probe.orderId() == null || probe.orderId().equals(orderId));
                if (ok) {
                    right++;
                } else {
                    misses.append("     %-58s expected %-6s got %s%n".formatted(probe.question(), probe.intent(),
                            calls.isEmpty() ? "no call" : calls.stream().map(c -> c.name() + c.arguments()).toList()));
                }
            }
            System.out.printf("%s: %d/%d right, %d prompt tokens per call on average%n%s", design.name(), right,
                    PROBES.size(), tokens / PROBES.size(), misses);
        }
    }
}
