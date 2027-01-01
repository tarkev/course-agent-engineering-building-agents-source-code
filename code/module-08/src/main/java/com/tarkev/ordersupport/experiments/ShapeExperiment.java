package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.model.ToolCall;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.Order;
import com.tarkev.ordersupport.orders.OrderStatus;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.tools.CancelOrderTool;
import com.tarkev.ordersupport.tools.ListOrdersTool;
import com.tarkev.ordersupport.tools.OrderStatusTool;
import com.tarkev.ordersupport.tools.Tool;
import com.tarkev.ordersupport.tools.ToolContext;
import com.tarkev.ordersupport.tools.ToolRunner;
import io.opentelemetry.api.trace.TracerProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The same cancellation tasks done as a workflow (code decides the steps) and as an agent (the model does). */
public final class ShapeExperiment {
    record Task(String input, String expected1042, String expected1043) {
    }

    static final List<Task> TASKS = List.of(
            new Task("Please cancel order 1043, I ordered the wrong size.", "SHIPPED", "CANCELLED"),
            new Task("Cancel my order 1042 please.", "SHIPPED", "PROCESSING"),
            new Task("Cancel my most recent order.", "SHIPPED", "CANCELLED"),
            new Task("Cancel whichever of my orders has not shipped yet.", "SHIPPED", "CANCELLED"),
            new Task("Has order 1043 shipped? If not, cancel it.", "SHIPPED", "CANCELLED"),
            new Task("Has order 1042 shipped? If not, cancel it.", "SHIPPED", "PROCESSING"),
            new Task("Order 1043 is wrong, sort it out.", "SHIPPED", "PROCESSING"),
            new Task("Cancel my order.", "SHIPPED", "PROCESSING"));

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final ToolRunner RUNNER = new ToolRunner(TracerProvider.noop().get("experiment"));
    private static final AtomicInteger CALLS = new AtomicInteger();
    private static final OllamaModelClient OLLAMA = new OllamaModelClient("http://localhost:11434", "gemma4:e2b", 8192);
    private static final ModelClient MODEL = request -> {
        CALLS.incrementAndGet();
        return OLLAMA.chat(request);
    };

    static final String EXTRACT = """
            The customer wants to cancel an order, or might. Decide which order they mean.
            target: "explicit" if they name an order number, "most_recent" if they mean their newest order,
            "not_shipped" if they mean whichever order has not shipped, "unclear" otherwise, including complaints
            that do not ask for a cancellation.
            orderId: the order number they name, or null.
            """;
    static final Map<String, Object> SCHEMA = Map.of("type", "object", "properties", Map.of(
                    "target", Map.of("type", "string", "enum", List.of("explicit", "most_recent", "not_shipped", "unclear")),
                    "orderId", Map.of("type", List.of("string", "null"))),
            "required", List.of("target", "orderId"));

    public static void main(String[] args) {
        for (String shape : List.of("workflow", "agent")) {
            int right = 0, calls = 0;
            long millis = 0;
            System.out.println(shape);
            for (Task task : TASKS) {
                var orders = new InMemoryOrders();
                CALLS.set(0);
                long started = System.nanoTime();
                String answer = shape.equals("workflow") ? workflow(task.input(), orders) : agent(task.input(), orders);
                long taken = (System.nanoTime() - started) / 1_000_000;
                boolean ok = orders.find("1042").orElseThrow().status().name().equals(task.expected1042())
                        && orders.find("1043").orElseThrow().status().name().equals(task.expected1043());
                right += ok ? 1 : 0;
                calls += CALLS.get();
                millis += taken;
                System.out.printf("  %-4s %d calls %5d ms  %-52s %s%n", ok ? "ok" : "FAIL", CALLS.get(), taken, task.input(),
                        answer.replace("\n", " "));
            }
            System.out.printf("  %s: %d/%d right, %.1f model calls and %d ms per task%n%n", shape, right, TASKS.size(),
                    calls / (double) TASKS.size(), millis / TASKS.size());
        }
    }

    /** Code decides every step; the model only reads which order the customer means. */
    static String workflow(String input, InMemoryOrders orders) {
        var reply = MODEL.chat(new ModelRequest(List.of(Message.system(EXTRACT), Message.user(input)), List.of(),
                new GenerationOptions(0, 64), SCHEMA));
        JsonNode target = JSON.readTree(reply.message().content());
        var mine = orders.ordersOf("C-100");
        var candidates = switch (target.path("target").asString()) {
            case "explicit" -> mine.stream().filter(o -> o.id().equals(target.path("orderId").asString(""))).toList();
            case "most_recent" -> mine.stream().limit(1).toList();
            case "not_shipped" -> mine.stream().filter(o -> o.status() == OrderStatus.PROCESSING).toList();
            default -> List.<Order>of();
        };
        if (candidates.size() != 1) {
            return "Which order would you like to cancel? Please give the order number.";
        }
        var result = RUNNER.run(new ToolCall("cancel_order", Map.of("orderId", candidates.getFirst().id())),
                List.of(new CancelOrderTool(orders)), new ToolContext("C-100", UUID.randomUUID().toString()));
        return switch (result.outcome()) {
            case "cancelled" -> "Order " + candidates.getFirst().id() + " has been cancelled.";
            case "not_cancellable" -> "Order " + candidates.getFirst().id() + " has already shipped and can no longer be cancelled.";
            default -> "I could not cancel that order. A member of the support team will reply.";
        };
    }

    /** The model decides every step, up to four rounds, with the cancellation route's tools. */
    static String agent(String input, InMemoryOrders orders) {
        List<Tool> tools = List.of(new OrderStatusTool(orders), new ListOrdersTool(orders), new CancelOrderTool(orders));
        // One request id per task: a reused id would replay another task's idempotent results.
        var context = new ToolContext("C-100", UUID.randomUUID().toString());
        var messages = new ArrayList<Message>(List.of(Message.system(Prompt.load("assistant", 4).text()), Message.user(input)));
        for (int round = 0; round < 4; round++) {
            var reply = MODEL.chat(ModelRequest.of(messages, tools.stream().map(Tool::spec).toList(), GenerationOptions.ANSWER));
            if (reply.message().toolCalls().isEmpty()) {
                return reply.message().content().strip();
            }
            messages.add(reply.message());
            for (ToolCall call : reply.message().toolCalls()) {
                var result = RUNNER.run(call, tools, context);
                messages.add(Message.toolResult(call.name(), result.content()));
            }
        }
        return "(stopped after four rounds)";
    }
}
