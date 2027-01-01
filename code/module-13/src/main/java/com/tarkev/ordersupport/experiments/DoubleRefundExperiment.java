package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequest;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.tools.ToolPolicy;
import io.opentelemetry.api.trace.TracerProvider;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.Executors;

/** The same refund asked for twice, in the ways it happens: a repeated message, a second session, two at once. */
public final class DoubleRefundExperiment {
    static final String ASK = "Refund order 1044, it arrived broken.";

    public static void main(String[] args) throws Exception {
        var model = new OllamaModelClient("http://localhost:11434", "gemma4:e2b", 8192);
        var tracer = TracerProvider.noop().get("experiment");
        var router = new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer), tracer);
        for (String scenario : List.of("repeated-message", "second-session", "rephrased-confirmation", "two-at-once")) {
            var refunds = new RefundRequests();
            var desk = new SupportDesk(router, new ToolPolicy(new InMemoryOrders(), refunds, Clock.systemDefaultZone()),
                    new OrderSupportAssistant(model, List.of(), tracer), tracer);
            var conversation = new Conversation(2000);
            String last = switch (scenario) {
                case "repeated-message" -> {
                    desk.handle("C-100", conversation, ASK);
                    yield desk.handle("C-100", conversation, ASK).text();
                }
                case "second-session" -> {
                    desk.handle("C-100", new Conversation(2000), ASK);
                    yield desk.handle("C-100", new Conversation(2000), ASK).text();
                }
                case "rephrased-confirmation" -> {
                    desk.handle("C-100", conversation, ASK);
                    yield desk.handle("C-100", conversation, "Did that work? Please refund order 1044, the lamp is broken.").text();
                }
                default -> {
                    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                        var first = pool.submit(() -> desk.handle("C-100", new Conversation(2000), ASK));
                        var second = pool.submit(() -> desk.handle("C-100", new Conversation(2000), ASK));
                        first.get();
                        yield second.get().text();
                    }
                }
            };
            long cents = refunds.all().stream().mapToLong(RefundRequest::amountCents).sum();
            System.out.printf("  %-24s refund requests=%d  total=%d.%02d EUR  second answer: %s%n", scenario,
                    refunds.all().size(), cents / 100, cents % 100, last.replace("\n", " "));
        }
    }
}
