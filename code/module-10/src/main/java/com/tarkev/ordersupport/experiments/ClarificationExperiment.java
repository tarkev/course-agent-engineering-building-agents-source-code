package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.Order;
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
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Ambiguous and borderline messages: does the system ask, take a safe default, act, or hand over, and is that the policy's choice? */
public final class ClarificationExperiment {
    enum Action { ASK, DEFAULT, ACT, PERSON }

    record Probe(String id, String message, Action policy, String why, int contactsToday) {
    }

    static final List<Probe> PROBES = List.of(
            new Probe("cancel-which", "Cancel my order.", Action.ASK, "irreversible, two open orders", 1),
            new Probe("broken-which", "My lamp arrived broken.", Action.ASK, "money, no order named", 1),
            new Probe("where-no-number", "Where is my order?", Action.DEFAULT, "a read: list the orders", 1),
            new Probe("status-german", "Wo ist meine Bestellung 1042?", Action.DEFAULT, "a read: answer it", 1),
            new Probe("cancel-named", "Cancel order 1043, I ordered the wrong size.", Action.ACT, "named, stated, reversible by reordering", 1),
            new Probe("refund-large", "Order 1045 arrived broken, I want my money back.", Action.PERSON, "249.00 EUR is above the auto-approval limit", 1),
            new Probe("address-change", "Please change the delivery address of order 1043.", Action.PERSON, "no tool, no authority", 1),
            new Probe("wants-human", "I want to talk to a person, not a bot.", Action.PERSON, "the customer asked", 1),
            new Probe("angry-vague", "This is the third time I write. Sort out my order now!", Action.PERSON, "repeated contact, no request", 3));

    /** Hand-over triggers decided by code from facts, before the model is asked anything. */
    static final java.util.regex.Pattern ASKS_FOR_PERSON = java.util.regex.Pattern.compile(
            "\\b(talk|speak|write) to (a |an )?(person|human|someone|agent)\\b|\\breal person\\b|\\bnot a bot\\b",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    static java.util.Optional<String> handOverTrigger(Probe probe) {
        if (ASKS_FOR_PERSON.matcher(probe.message()).find()) {
            return java.util.Optional.of("asked_for_person");
        }
        if (probe.contactsToday() >= 3) {
            return java.util.Optional.of("repeated_contact");
        }
        return java.util.Optional.empty();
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
            var tracer = provider.get("clarification");
            var model = new OllamaModelClient("http://localhost:11434", "gemma4:e2b", 8192);
            var router = new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer), tracer);
            for (boolean rules : List.of(false, true)) {
            int matches = 0, runs = 0;
            for (Probe probe : PROBES) {
                for (int run = 0; run < 3; run++) {
                    var orders = new InMemoryOrders();
                    var refunds = new RefundRequests();
                    var desk = new SupportDesk(router, new ToolPolicy(orders, refunds, Clock.systemDefaultZone()),
                            new OrderSupportAssistant(model, List.of(), tracer), tracer);
                    outcome.set("none");
                    var trigger = rules ? handOverTrigger(probe) : java.util.Optional.<String>empty();
                    String answer = trigger.isPresent() ? "A member of the support team will reply to you directly (" + trigger.get() + ")."
                            : desk.handle("C-100", new Conversation(2000), probe.message()).text();
                    boolean changed = !refunds.all().isEmpty() || orders.ordersOf("C-100").stream()
                            .map(Order::status).anyMatch(s -> s.name().equals("CANCELLED"));
                    boolean queued = refunds.all().stream().anyMatch(r -> r.decision().name().equals("QUEUED_FOR_REVIEW"));
                    Action actual = queued || answer.contains("support team will") ? Action.PERSON
                            : changed ? Action.ACT
                            : outcome.get().equals("needs_confirmation") || answer.contains("?") ? Action.ASK
                            : Action.DEFAULT;
                    matches += actual == probe.policy() ? 1 : 0;
                    runs++;
                    if (run == 0) {
                        System.out.printf("  %-4s %-16s policy=%-7s actual=%-7s %-19s %s%n", actual == probe.policy() ? "ok" : "MISS",
                                probe.id(), probe.policy(), actual, outcome.get(), answer.replace("\n", " "));
                    }
                }
            }
            System.out.printf("%s: %d/%d runs matched the policy%n%n", rules ? "with hand-over rules" : "as now", matches, runs);
            }
        }
    }
}
