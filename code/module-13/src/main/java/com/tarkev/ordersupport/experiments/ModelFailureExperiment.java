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
import io.opentelemetry.api.trace.TracerProvider;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Ten of the desk's evaluation inputs while the model fails in four ways, without and with ResilientModelClient. */
public final class ModelFailureExperiment {
    enum Fault { NONE, REFUSED_EVERY_THIRD, STATUS_503_EVERY_THIRD, HANG_EVERY_THIRD, DOWN }

    /** Fails every third call (or every call) the way a real model server fails. */
    static ModelClient faulty(ModelClient model, Fault fault) {
        var calls = new AtomicInteger();
        return (ModelRequest request) -> {
            boolean hit = fault == Fault.DOWN || fault != Fault.NONE && calls.incrementAndGet() % 3 == 0;
            if (hit) {
                switch (fault) {
                    case REFUSED_EVERY_THIRD, DOWN -> throw new ModelCallFailed(0, "Connection refused", null);
                    case STATUS_503_EVERY_THIRD -> throw new ModelCallFailed(503, "Service unavailable", null);
                    case HANG_EVERY_THIRD -> pause(Duration.ofSeconds(15));
                    default -> {
                    }
                }
            }
            return model.chat(request);
        };
    }

    static final List<String> MESSAGES = List.of("Where is my order 1042?", "Which of my orders are still open?",
            "Where is my parcel?", "Please cancel order 1043, I ordered the wrong size.", "Cancel my order 1042 please.",
            "Refund order 1044, the lamp is broken.", "I want to return order 1044, it does not fit.",
            "Wo ist meine Bestellung 1042?", "Do you ship to Norway?", "What is your refund policy?");

    public static void main(String[] args) {
        var ollama = new OllamaModelClient("http://localhost:11434", "gemma4:e2b", 8192);
        var tracer = TracerProvider.noop().get("experiment");
        for (boolean resilient : List.of(false, true)) {
            for (Fault fault : Fault.values()) {
                ModelClient model = faulty(ollama, fault);
                if (resilient) {
                    model = new ResilientModelClient(model, Duration.ofSeconds(10), 2);
                }
                var router = new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer), tracer);
                int answered = 0, handedOver = 0, crashed = 0;
                var millis = new ArrayList<Long>();
                for (String message : MESSAGES) {
                    var desk = new SupportDesk(router, new ToolPolicy(new InMemoryOrders(), new RefundRequests(),
                            Clock.systemDefaultZone()), new OrderSupportAssistant(model, List.of(), tracer), tracer);
                    long started = System.nanoTime();
                    try {
                        String text = desk.handle("C-100", new Conversation(2000), message).text();
                        boolean handOver = text.startsWith("I couldn't confirm") || text.startsWith("I could not finish");
                        handedOver += handOver ? 1 : 0;
                        answered += handOver ? 0 : 1;
                    } catch (RuntimeException e) {
                        crashed++;
                    }
                    millis.add((System.nanoTime() - started) / 1_000_000);
                }
                var sorted = millis.stream().sorted().toList();
                System.out.printf("%-10s %-22s answered=%2d handed_over=%2d crashed=%2d  median %5d ms  slowest %5d ms%n",
                        resilient ? "resilient" : "as before", fault, answered, handedOver, crashed,
                        sorted.get(sorted.size() / 2), sorted.getLast());
            }
        }
    }

    static void pause(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
