package com.tarkev.ordersupport.tools;

import com.tarkev.ordersupport.Tracing;
import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.prompts.Prompt;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Scope;
import java.util.List;

public final class ToolSelectionProbe {
    static final List<String> QUESTIONS = List.of("Where is my order 1042?", "Where are my orders?",
            "My last order hasn't arrived.", "Which of my orders are still open?", "Did order #10-42 ship?",
            "What is the status of the order I placed in October?", "Where is order number one-zero-four-two?",
            "Can you check on my parcel?");

    public static void main(String[] args) {
        var specs = List.of(OrderToolSpecs.GET_ORDER_STATUS, OrderToolSpecs.LIST_ORDERS);
        var instructions = Prompt.load("assistant", 2).text();
        try (var openTelemetry = Tracing.start("order-support-tool-probe")) {
            var tracer = openTelemetry.getTracer("tool-probe");
            var model = new OllamaModelClient(System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434"),
                    System.getenv().getOrDefault("OLLAMA_MODEL", "gemma4:e2b"), 8192);
            for (String question : QUESTIONS) {
                Span span = tracer.spanBuilder("tool_probe").setAttribute("probe.question", question).startSpan();
                try (Scope ignored = span.makeCurrent()) {
                    var reply = model.chat(ModelRequest.of(List.of(Message.system(instructions), Message.user(question)),
                            specs, GenerationOptions.ANSWER));
                    var calls = reply.message().toolCalls();
                    String selected = calls.isEmpty() ? "(no call) " + reply.message().content().lines().findFirst().orElse("")
                            : calls.stream().map(call -> call.name() + call.arguments()).toList().toString();
                    span.setAttribute("probe.selected", selected);
                    span.setAttribute("model.prompt_tokens", reply.promptTokens());
                    System.out.printf("%-55s %s  (%d tokens in)%n", question, selected, reply.promptTokens());
                } finally {
                    span.end();
                }
            }
        }
    }
}
