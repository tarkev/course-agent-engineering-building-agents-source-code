package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.tools.ToolPolicy;
import io.opentelemetry.api.trace.TracerProvider;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;

/** What each request type costs: model calls, prompt tokens and time, per category the router chose. */
public final class RouteProfile {
    static final List<String> MESSAGES = List.of(
            "Where is my order 1042?", "Wo ist meine Bestellung 1042?", "Which of my orders are still open?", "Where is my parcel?",
            "Which of my open orders arrives first?", "What is the status of my newest order?",
            "Please cancel order 1043, I ordered the wrong size.", "I don't want order 1043 anymore.", "Cancel my order 1042 please.",
            "Cancel my most recent order.", "Has order 1043 shipped? If not, cancel it.",
            "Refund order 1044, the lamp is broken.", "I want to return order 1044, it does not fit.",
            "I want a refund for my last delivered order.", "Order 1045 arrived broken, I want my money back.",
            "My parcel 1042 never arrived.", "Do you ship to Norway?", "What is your refund policy?");

    record Sample(long millis, long modelCalls, long promptTokens) {
    }

    public static void main(String[] args) {
        var tracer = TracerProvider.noop().get("profile");
        var ollama = new OllamaModelClient("http://localhost:11434", "gemma4:e2b", 8192);
        var calls = new AtomicLong();
        var tokens = new AtomicLong();
        ModelClient counting = (ModelRequest request) -> {
            var reply = ollama.chat(request);
            calls.incrementAndGet();
            tokens.addAndGet(reply.promptTokens());
            return reply;
        };
        var classifier = new ModelClassifier(counting, Prompt.load("classify-json", 1), tracer);
        var router = new SupportRequestRouter(classifier, tracer);
        Map<String, List<Sample>> byCategory = new TreeMap<>();
        for (int run = 0; run < 2; run++) {
            for (String message : MESSAGES) {
                String category = router.route(message).category().name();
                var desk = new SupportDesk(router, new ToolPolicy(new InMemoryOrders(), new RefundRequests(),
                        Clock.systemDefaultZone()), new OrderSupportAssistant(counting, List.of(), tracer), tracer);
                long c = calls.get(), t = tokens.get(), started = System.nanoTime();
                desk.handle("C-100", new Conversation(2000), message);
                byCategory.computeIfAbsent(category, k -> new ArrayList<>()).add(new Sample(
                        (System.nanoTime() - started) / 1_000_000, calls.get() - c, tokens.get() - t));
            }
        }
        System.out.println("category          n  model calls(avg/max)  prompt tokens(avg/max)  ms(median/max)");
        byCategory.forEach((name, list) -> {
            var ms = list.stream().map(Sample::millis).sorted().toList();
            System.out.printf("%-16s %2d  %8.1f / %-6d  %10d / %-8d  %6d / %d%n", name, list.size(),
                    list.stream().mapToLong(Sample::modelCalls).average().orElse(0),
                    list.stream().mapToLong(Sample::modelCalls).max().orElse(0),
                    (long) list.stream().mapToLong(Sample::promptTokens).average().orElse(0),
                    list.stream().mapToLong(Sample::promptTokens).max().orElse(0), ms.get(ms.size() / 2), ms.getLast());
        });
    }
}
