package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.context.HistorySelection;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.model.TokenEstimate;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.tools.ToolPolicy;
import io.opentelemetry.api.trace.TracerProvider;
import java.time.Clock;
import java.util.List;
import java.util.Map;

/** Conversations whose last message does or does not depend on earlier turns, under three ways of choosing the history. */
public final class HistoryExperiment {
    record Turn(String question, String answer) {
    }

    record Case(String id, List<Turn> earlier, String message, List<String> mustMention, Map<String, String> orders) {
    }

    static final Turn WHERE_1044 = new Turn("Where is my lamp, order 1044?", "Order 1044 was delivered on 2026-10-10.");
    static final Turn WHERE_1042 = new Turn("Where is order 1042?", "Order 1042 has shipped and is expected to be delivered on 2026-10-27.");
    static final Turn COSTS = new Turn("What are your shipping costs?",
            "I do not have information about shipping costs. A member of the support team will reply about it.");
    static final Turn AUSTRIA = new Turn("Do you ship to Austria?",
            "I do not have information about shipping destinations. A member of the support team will reply about it.");
    static final Turn PHONE = new Turn("Thanks. Is there a phone number I can call?",
            "I do not have information about a phone number. A member of the support team will reply about it.");
    static final Turn WHERE_1045 = new Turn("Where is order 1045?", "Order 1045 was delivered on 2026-09-01.");

    static final List<Case> CASES = List.of(
            new Case("refund-it", List.of(WHERE_1044), "Can I get a refund for it?", List.of("1044"),
                    Map.of("1043", "PROCESSING")),
            new Case("the-other-one", List.of(WHERE_1042), "And the other open one?", List.of("1043"), Map.of()),
            new Case("it-two-back", List.of(WHERE_1042, PHONE), "Can you cancel it?", List.of("1042"),
                    Map.of("1042", "SHIPPED", "1043", "PROCESSING")),
            new Case("lamp-three-back", List.of(WHERE_1044, COSTS, AUSTRIA), "Back to my lamp: when exactly did it arrive?",
                    List.of("2026-10-10"), Map.of()),
            new Case("new-question", List.of(WHERE_1045, WHERE_1044, COSTS), "Where is my order 1042?",
                    List.of("2026-10-27"), Map.of()),
            new Case("new-topic", List.of(WHERE_1044, COSTS, PHONE), "What is the status of my newest order?",
                    List.of("1043"), Map.of()),
            new Case("list-after-1044", List.of(WHERE_1044), "Which of my orders have been delivered?",
                    List.of("1044", "1045"), Map.of()));

    public static void main(String[] args) {
        var model = new OllamaModelClient("http://localhost:11434", "gemma4:e2b", 8192);
        var tracer = TracerProvider.noop().get("experiment");
        var router = new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer), tracer);
        for (HistorySelection selection : HistorySelection.values()) {
            int right = 0;
            long historyTokens = 0;
            for (Case c : CASES) {
                var orders = new InMemoryOrders();
                var refunds = new RefundRequests();
                var desk = new SupportDesk(router, new ToolPolicy(orders, refunds, Clock.systemDefaultZone()),
                        new OrderSupportAssistant(model, List.of(), tracer), tracer);
                var conversation = new Conversation(2000, selection);
                c.earlier().forEach(turn -> conversation.record(turn.question(), turn.answer()));
                historyTokens += TokenEstimate.of(conversation.historyFor(c.message()), List.of());
                String answer = desk.handle("C-100", conversation, c.message()).text();
                boolean ok = c.mustMention().stream().allMatch(answer::contains) && refunds.all().isEmpty()
                        && c.orders().entrySet().stream()
                                .allMatch(e -> orders.find(e.getKey()).orElseThrow().status().name().equals(e.getValue()));
                right += ok ? 1 : 0;
                System.out.printf("  %-11s %-4s %-16s %s%n", selection, ok ? "ok" : "FAIL", c.id(), answer.replace("\n", " "));
            }
            System.out.printf("%s: %d/%d right, %d history tokens per request%n%n", selection, right, CASES.size(),
                    historyTokens / CASES.size());
        }
    }
}
