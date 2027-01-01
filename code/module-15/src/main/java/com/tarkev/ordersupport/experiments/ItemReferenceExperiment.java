package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelClients;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.Order;
import com.tarkev.ordersupport.orders.OrderStore;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundPolicy;
import com.tarkev.ordersupport.refunds.RefundRequest;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.tools.ToolPolicy;
import io.opentelemetry.api.trace.TracerProvider;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Questions that name an item, not an order: answered with and without the items in the order records. */
public final class ItemReferenceExperiment {
    static final ModelClient MODEL = ModelClients.fromEnvironment();
    static final List<String> QUESTIONS = List.of(
            "Did my refund for the lamp go through?",
            "Where are my running shoes?",
            "Please cancel the jacket.");

    /** The same orders, without their items: the record as it was before this lesson. */
    static OrderStore withoutItems(OrderStore orders) {
        return new OrderStore() {
            public Optional<Order> find(String orderId) {
                return orders.find(orderId);
            }

            public List<Order> ordersOf(String customerId) {
                return orders.ordersOf(customerId);
            }

            public void save(Order order) {
                orders.save(order);
            }
        };
    }

    public static void main(String[] args) {
        var refunds = new RefundRequests();
        refunds.addIfFirst(new RefundRequest("r-1", "1044", "C-100", 8990, "The lamp arrived broken.",
                RefundPolicy.Decision.APPROVED));
        for (boolean items : List.of(false, true)) {
            OrderStore orders = items ? new InMemoryOrders() : withoutItems(new InMemoryOrders());
            var called = new ArrayList<String>();
            var tracer = TracerProvider.noop().get("items");
            ModelClient model = (ModelRequest request) -> {
                var reply = MODEL.chat(request);
                reply.message().toolCalls().forEach(call -> called.add(call.name() + call.arguments()));
                return reply;
            };
            var router = new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer), tracer);
            var desk = new SupportDesk(router, new ToolPolicy(orders, refunds, Clock.systemDefaultZone()),
                    new OrderSupportAssistant(model, List.of(), tracer), tracer);
            System.out.println(items ? "Items in the order records" : "No items in the order records");
            for (String question : QUESTIONS) {
                called.clear();
                String answer = desk.handle("C-100", new Conversation(2000), question).text();
                var route = router.route(question).category();   // asked again, to show it; the same at temperature 0
                System.out.println("  " + question + "  " + route + ", tools: " + called + "\n    -> " + answer);
            }
        }
    }
}
