package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.model.ModelCallFailed;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.model.ResilientModelClient;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.tools.ToolPolicy;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.SpanProcessor;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Six requests while the model is healthy, slow (3 s added to every call) or down, through the desk as Main builds it. */
public final class DegradationExperiment {
    enum Model { HEALTHY, SLOW, DOWN }

    static final List<String> MESSAGES = List.of("Where is my order 1042?", "When will order 1043 arrive?",
            "Which of my orders are still open?", "Cancel order 1043, I ordered the wrong size.",
            "Refund order 1044, the lamp is broken.", "Do you ship to Norway?");

    static ModelClient as(Model state, ModelClient model) {
        return (ModelRequest request) -> {
            if (state == Model.DOWN) {
                throw new ModelCallFailed(0, "Connection refused", null);
            }
            if (state == Model.SLOW) {
                try {
                    Thread.sleep(3_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            }
            return model.chat(request);
        };
    }

    public static void main(String[] args) {
        var outcome = new AtomicReference<String>();
        SpanProcessor watch = new SpanProcessor() {
            public void onStart(Context parent, ReadWriteSpan span) {
            }

            public boolean isStartRequired() {
                return false;
            }

            public void onEnd(ReadableSpan span) {
                String value = span.getAttribute(AttributeKey.stringKey("assistant.outcome"));
                if (value != null) {
                    outcome.set(value);
                }
            }

            public boolean isEndRequired() {
                return true;
            }
        };
        try (var provider = SdkTracerProvider.builder().addSpanProcessor(watch).build()) {
            var tracer = provider.get("degradation");
            var ollama = new OllamaModelClient("http://localhost:11434", "gemma4:e2b", 8192);
            for (Model state : Model.values()) {
                ModelClient model = new ResilientModelClient(as(state, ollama), Duration.ofSeconds(10), 2);
                var router = new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer), tracer);
                for (String message : MESSAGES) {
                    var orders = new InMemoryOrders();
                    var desk = new SupportDesk(router, new ToolPolicy(orders, new RefundRequests(), Clock.systemDefaultZone()),
                            new OrderSupportAssistant(model, List.of(), tracer), tracer);
                    long started = System.nanoTime();
                    String answer = desk.handle("C-100", new Conversation(2000), message).text();
                    System.out.printf("  %-8s %6d ms  %-18s %-45s %s%n", state, (System.nanoTime() - started) / 1_000_000,
                            outcome.get(), message, answer.replace("\n", " "));
                }
            }
        }
    }
}
