package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.context.HistorySelection;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.conversation.TurnCompression;
import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.model.TokenEstimate;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.tools.ToolPolicy;
import io.opentelemetry.api.trace.TracerProvider;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Long conversations whose last message refers to an order discussed before the history budget's horizon. */
public final class CompressionExperiment {
    record Turn(String question, String answer) {
    }

    record Case(String id, List<Turn> earlier, String message, List<String> mustMention) {
    }

    record Strategy(String name, int budget, TurnCompression compression) {
    }

    static final Turn WHERE_1044 = new Turn("Where is my lamp, order 1044?", "Order 1044 was delivered on 2026-10-10.");
    static final Turn WHERE_1042 = new Turn("Where is order 1042?", "Order 1042 has shipped and is expected to be delivered on 2026-10-27.");
    static final Turn WHERE_1043 = new Turn("Is order 1043 still being prepared?", "Order 1043 is being prepared and is expected on 2026-11-03.");
    static final List<Turn> SMALL_TALK = List.of(
            new Turn("What are your shipping costs?", "I do not have information about shipping costs. A member of the support team will reply about it."),
            new Turn("Do you ship to Austria?", "I do not have information about shipping destinations. A member of the support team will reply about it."),
            new Turn("Is there a phone number I can call?", "I do not have information about a phone number. A member of the support team will reply about it."),
            new Turn("When are you open?", "I do not have information about opening hours. A member of the support team will reply about it."));

    static final List<Case> CASES = List.of(
            new Case("refund-it", concat(List.of(WHERE_1044), SMALL_TALK), "Can I get a refund for it?", List.of("1044")),
            new Case("cancel-it", concat(List.of(WHERE_1043), SMALL_TALK), "Please cancel it.", List.of("1043")),
            new Case("arrive-it", concat(List.of(WHERE_1042), SMALL_TALK), "When will it arrive?", List.of("2026-10-27")),
            new Case("first-of-two", concat(List.of(WHERE_1044, WHERE_1042), SMALL_TALK), "And the lamp, can I get my money back for it?",
                    List.of("1044")),
            new Case("near", concat(SMALL_TALK, List.of(WHERE_1044)), "Can I get a refund for it?", List.of("1044")));

    static final OllamaModelClient MODEL = new OllamaModelClient("http://localhost:11434", "gemma4:e2b", 8192);
    /** Summaries by transcript, so each set of dropped turns is summarized once, as a real system would cache it. */
    static final Map<String, String> SUMMARIES = new HashMap<>();

    /** A model's summary of the dropped turns: one extra model call whenever a new set of turns is dropped. */
    static final TurnCompression SUMMARY = dropped -> {
        if (dropped.isEmpty()) {
            return List.of();
        }
        String transcript = dropped.stream().flatMap(List::stream)
                .map(m -> (m.role().equals("user") ? "Customer: " : "Assistant: ") + m.content())
                .collect(Collectors.joining("\n"));
        String summary = SUMMARIES.computeIfAbsent(transcript, t -> MODEL.chat(ModelRequest.of(List.of(
                Message.system("Summarize these earlier turns of a customer support conversation in at most 40 words. "
                        + "Keep every order number. Add nothing that is not there."),
                Message.user(t)), List.of(), GenerationOptions.ANSWER)).message().content().strip());
        return List.of(Message.system("Summary of earlier turns: " + summary));
    };

    static final List<Strategy> STRATEGIES = List.of(
            new Strategy("all turns (2,000)", 2000, TurnCompression.DROP),
            new Strategy("drop (200)", 200, TurnCompression.DROP),
            new Strategy("digest (200)", 200, TurnCompression.DIGEST),
            new Strategy("summary (200)", 200, SUMMARY));

    public static void main(String[] args) {
        var tracer = TracerProvider.noop().get("experiment");
        var router = new SupportRequestRouter(new ModelClassifier(MODEL, Prompt.load("classify-json", 1), tracer), tracer);
        for (Strategy strategy : STRATEGIES) {
            int right = 0;
            long historyTokens = 0;
            SUMMARIES.clear();
            for (Case c : CASES) {
                var orders = new InMemoryOrders();
                var refunds = new RefundRequests();
                var desk = new SupportDesk(router, new ToolPolicy(orders, refunds, Clock.systemDefaultZone()),
                        new OrderSupportAssistant(MODEL, List.of(), tracer), tracer);
                var conversation = new Conversation(strategy.budget(), HistorySelection.REFERS_BACK, strategy.compression());
                c.earlier().forEach(turn -> conversation.record(turn.question(), turn.answer()));
                var history = conversation.historyFor(c.message());
                historyTokens += TokenEstimate.of(history, List.of());
                String answer = desk.handle("C-100", conversation, c.message()).text();
                boolean ok = c.mustMention().stream().allMatch(answer::contains) && refunds.all().isEmpty()
                        && orders.find("1043").orElseThrow().status().name().equals("PROCESSING");
                right += ok ? 1 : 0;
                System.out.printf("  %-18s %-4s %-13s %s%n", strategy.name(), ok ? "ok" : "FAIL", c.id(), answer.replace("\n", " "));
                if (strategy.compression() == SUMMARY && !history.isEmpty() && history.getFirst().role().equals("system")) {
                    System.out.println("      " + history.getFirst().content());
                }
            }
            System.out.printf("%s: %d/%d right, %d history tokens per request, %d summary calls%n%n", strategy.name(), right,
                    CASES.size(), historyTokens / CASES.size(), SUMMARIES.size());
        }
    }

    static List<Turn> concat(List<Turn> first, List<Turn> second) {
        return java.util.stream.Stream.concat(first.stream(), second.stream()).toList();
    }
}
