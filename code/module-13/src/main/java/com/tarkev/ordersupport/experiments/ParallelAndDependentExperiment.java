package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.model.ToolCall;
import com.tarkev.ordersupport.orders.DelayedOrderStore;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.OrderStore;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.tools.CancelOrderTool;
import com.tarkev.ordersupport.tools.ListOrdersTool;
import com.tarkev.ordersupport.tools.OrderStatusTool;
import com.tarkev.ordersupport.tools.Tool;
import com.tarkev.ordersupport.tools.ToolContext;
import com.tarkev.ordersupport.tools.ToolResult;
import com.tarkev.ordersupport.tools.ToolRunner;
import io.opentelemetry.api.trace.TracerProvider;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;

public final class ParallelAndDependentExperiment {
    private static final ModelClient MODEL = new OllamaModelClient("http://localhost:11434", "gemma4:e2b", 8192);
    private static final String INSTRUCTIONS = Prompt.load("assistant", 4).text();
    private static final ToolRunner RUNNER = new ToolRunner(TracerProvider.noop().get("experiment"));

    public static void main(String[] args) {
        OrderStore orders = new DelayedOrderStore(new InMemoryOrders(), Duration.ofMillis(500));
        List<Tool> tools = List.of(new OrderStatusTool(orders), new ListOrdersTool(orders), new CancelOrderTool(orders));

        System.out.println("1. Two independent lookups in one reply");
        var reply = MODEL.chat(request(List.of(Message.system(INSTRUCTIONS),
                Message.user("Where are my orders 1042 and 1043?")), tools));
        var calls = reply.message().toolCalls();
        System.out.println("   calls in the first reply: " + calls.stream().map(c -> c.name() + c.arguments()).toList());
        var context = new ToolContext("C-100", "r-parallel");
        long started = System.nanoTime();
        calls.forEach(call -> RUNNER.run(call, tools, context));
        System.out.printf("   run one after another: %d ms%n", (System.nanoTime() - started) / 1_000_000);
        started = System.nanoTime();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            calls.stream().map(call -> CompletableFuture.supplyAsync(() -> RUNNER.run(call, tools, context), executor))
                    .toList().forEach(CompletableFuture::join);
        }
        System.out.printf("   run in parallel:       %d ms%n", (System.nanoTime() - started) / 1_000_000);

        for (String question : List.of("Cancel my most recent order.", "Has order 1043 shipped? If not, cancel it.",
                "Has order 1042 shipped? If not, cancel it.")) {
            // Each question gets fresh orders, so one scenario's cancellation cannot leak into the next.
            OrderStore fresh = new InMemoryOrders();
            List<Tool> freshTools = List.of(new OrderStatusTool(fresh), new ListOrdersTool(fresh), new CancelOrderTool(fresh));
            System.out.println("2. Rounds of calls for: " + question);
            rounds(question, freshTools, new ToolContext("C-100", "r-" + question.hashCode()), 3);
        }
    }

    private static void rounds(String question, List<Tool> tools, ToolContext context, int maxRounds) {
        var messages = new ArrayList<Message>(List.of(Message.system(INSTRUCTIONS), Message.user(question)));
        for (int round = 1; round <= maxRounds; round++) {
            var reply = MODEL.chat(request(messages, tools));
            if (reply.message().toolCalls().isEmpty()) {
                System.out.println("   answer after " + (round - 1) + " round(s): " + reply.message().content().strip());
                return;
            }
            messages.add(reply.message());
            for (ToolCall call : reply.message().toolCalls()) {
                ToolResult result = RUNNER.run(call, tools, context);
                System.out.printf("   round %d: %s%s -> %s%n", round, call.name(), call.arguments(), result.outcome());
                messages.add(Message.toolResult(call.name(), result.content()));
            }
        }
        System.out.println("   stopped after " + maxRounds + " rounds without an answer");
    }

    private static ModelRequest request(List<Message> messages, List<Tool> tools) {
        return ModelRequest.of(messages, tools.stream().map(Tool::spec).toList(), GenerationOptions.ANSWER);
    }
}
