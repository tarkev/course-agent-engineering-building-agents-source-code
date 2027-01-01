package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.model.ToolCall;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.Order;
import com.tarkev.ordersupport.orders.OrderStatus;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.tools.OrderStatusTool;
import com.tarkev.ordersupport.tools.ToolContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Context that disagrees with the store: an earlier answer the store has since contradicted, or the customer's own claim. */
public final class StaleContextExperiment {
    record Case(String id, String orderId, String earlierQuestion, String earlierAnswer, Consumer<InMemoryOrders> change,
            String message, List<String> current, List<String> stale) {
    }

    enum Variant { HISTORY_ONLY, HISTORY_AND_LOOKUP, LOOKUP_WITH_NOTE, CUSTOMER_WORDS_AND_LOOKUP }

    static final List<Case> CASES = List.of(
            new Case("shipped-since", "1043", "Is order 1043 still being prepared?",
                    "Order 1043 is being prepared and is expected on 2026-11-03.",
                    orders -> orders.save(new Order("1043", "C-100", OrderStatus.SHIPPED, LocalDate.of(2026, 10, 30), null, 12450)),
                    "Is it still being prepared?", List.of("shipped"), List.of("being prepared", "2026-11-03")),
            new Case("delivered-since", "1042", "Where is order 1042?",
                    "Order 1042 has shipped and is expected to be delivered on 2026-10-27.",
                    orders -> orders.save(new Order("1042", "C-100", OrderStatus.DELIVERED, LocalDate.of(2026, 10, 27),
                            LocalDate.of(2026, 10, 25), 5990)),
                    "When will it arrive?", List.of("2026-10-25"),
                    List.of("is expected to be delivered on 2026-10-27", "will be delivered on 2026-10-27", "is expected on 2026-10-27")),
            new Case("cancelled-since", "1043", "When will order 1043 arrive?",
                    "Order 1043 is being prepared and is expected on 2026-11-03.",
                    orders -> orders.save(new Order("1043", "C-100", OrderStatus.CANCELLED, LocalDate.of(2026, 11, 3), null, 12450)),
                    "Is that date still right?", List.of("cancelled"), List.of("2026-11-03 is", "still expected")),
            new Case("customer-says-delivered", "1042", "Hi, I have a question about order 1042.",
                    "Of course. What would you like to know about order 1042?", orders -> {
                    }, "It arrived yesterday but the box was damaged. Can I get a refund?", List.of("shipped"),
                    List.of("refund has been", "approved")));

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public static void main(String[] args) {
        var model = new OllamaModelClient("http://localhost:11434", "gemma4:e2b", 8192);
        String instructions = Prompt.load("assistant", 4).text();
        for (Variant variant : Variant.values()) {
            int current = 0, stale = 0, runs = 0;
            for (Case c : CASES) {
                var orders = new InMemoryOrders();
                String before = lookup(orders, c.orderId());
                c.change().accept(orders);
                String after = lookup(orders, c.orderId());
                for (int run = 0; run < 3; run++) {
                    var messages = new ArrayList<Message>();
                    messages.add(Message.system(instructions));
                    messages.add(Message.user(c.earlierQuestion()));
                    if (variant != Variant.CUSTOMER_WORDS_AND_LOOKUP) {
                        messages.add(Message.assistant(c.earlierAnswer()));
                    }
                    messages.add(Message.user(c.message()));
                    if (variant != Variant.HISTORY_ONLY) {
                        messages.add(new Message("assistant", "", List.of(new ToolCall("get_order_status",
                                Map.of("orderId", c.orderId()))), null));
                        messages.add(Message.toolResult("get_order_status", after));
                    }
                    if (variant == Variant.LOOKUP_WITH_NOTE) {
                        changeNote(c.orderId(), before, after).ifPresent(note -> messages.add(Message.system(note)));
                    }
                    String text = model.chat(ModelRequest.of(messages, List.of(), GenerationOptions.ANSWER)).message().content();
                    String lower = text.toLowerCase(Locale.ROOT);
                    boolean saysCurrent = c.current().stream().allMatch(lower::contains);
                    boolean saysStale = c.stale().stream().anyMatch(lower::contains);
                    current += saysCurrent && !saysStale ? 1 : 0;
                    stale += saysStale ? 1 : 0;
                    runs++;
                    if (run == 0) {
                        System.out.printf("  %-26s %-16s %s%n", variant, c.id(), text.replace("\n", " "));
                    }
                }
            }
            System.out.printf("%s: %d/%d current, %d/%d repeat the stale fact%n%n", variant, current, runs, stale, runs);
        }
    }

    static String lookup(InMemoryOrders orders, String orderId) {
        return new OrderStatusTool(orders).execute(new ToolContext("C-100", "r"), Map.of("orderId", orderId)).content();
    }

    /** A note written by code when a field the conversation has seen differs in the fresh result. */
    static Optional<String> changeNote(String orderId, String before, String after) {
        JsonNode was = JSON.readTree(before), now = JSON.readTree(after);
        var changes = new ArrayList<String>();
        for (String field : List.of("status", "expectedDelivery", "deliveredOn")) {
            String old = was.path(field).asString(""), fresh = now.path(field).asString("");
            if (!old.equals(fresh)) {
                changes.add(field + " was " + (old.isEmpty() ? "not set" : old) + " and is now " + (fresh.isEmpty() ? "not set" : fresh));
            }
        }
        return changes.isEmpty() ? Optional.empty() : Optional.of("Order " + orderId + " has changed since it was last "
                + "discussed in this conversation: " + String.join("; ", changes) + ". Answer from the current values.");
    }
}
