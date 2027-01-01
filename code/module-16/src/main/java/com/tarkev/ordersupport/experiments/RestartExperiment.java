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
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.tools.ToolPolicy;
import io.opentelemetry.api.trace.TracerProvider;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A restart between two messages: the shop's orders and refund requests survive (they are the shop's systems), and
 * everything the assistant keeps in its own process is built again from nothing.
 */
public final class RestartExperiment {
    /** The shop's systems of record, which a restart of the assistant does not touch. */
    static final InMemoryOrders ORDERS = new InMemoryOrders();
    static final RefundRequests REFUNDS = new RefundRequests();
    static final ModelClient MODEL = ModelClients.fromEnvironment();
    /** Set to make the process die after the next tool call, before the answer: the model call that would write it fails hard. */
    static final AtomicBoolean DIE_BEFORE_ANSWER = new AtomicBoolean();

    record Assistant(SupportDesk desk, Conversation conversation) {
    }

    /** What a fresh process builds: router, desk, assistant, runner and idempotency record, and an empty conversation. */
    static Assistant start() {
        var tracer = TracerProvider.noop().get("restart");
        ModelClient model = (ModelRequest request) -> {
            boolean answerStep = request.messages().stream().anyMatch(m -> m.role().equals("tool"));
            if (answerStep && DIE_BEFORE_ANSWER.getAndSet(false)) {
                throw new Error("process killed");
            }
            return MODEL.chat(request);
        };
        var router = new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer), tracer);
        var desk = new SupportDesk(router, new ToolPolicy(ORDERS, REFUNDS, Clock.systemDefaultZone()),
                new OrderSupportAssistant(model, List.of(), tracer), tracer);
        return new Assistant(desk, new Conversation(2000));
    }

    static String say(Assistant assistant, String message) {
        try {
            return assistant.desk().handle("C-100", assistant.conversation(), message).text();
        } catch (Error e) {
            return "(no answer: " + e.getMessage() + ")";
        }
    }

    public static void main(String[] args) {
        var before = start();
        System.out.println("follow-up:        " + say(before, "Where is my lamp, order 1044?"));
        var after = start();
        System.out.println("  after restart:  " + say(after, "Can I get a refund for it?"));

        before = start();
        DIE_BEFORE_ANSWER.set(true);
        System.out.println("write, then death: " + say(before, "Cancel order 1043, I ordered the wrong size."));
        after = start();
        System.out.println("  order 1043 is " + ORDERS.find("1043").orElseThrow().status() + "; the customer asks again: "
                + say(after, "Cancel order 1043, I ordered the wrong size."));

        before = start();
        System.out.println("proposal:         " + say(before, "I want a refund for my last delivered order."));
        after = start();
        System.out.println("  after restart:  " + say(after, "Refund order 1044, it arrived broken."));
        System.out.println("  refund requests for 1044: " + REFUNDS.all().stream().filter(r -> r.orderId().equals("1044")).count());

        before = start();
        System.out.println("return:           " + say(before, "I want to return order 1045, it does not fit."));
        System.out.println("  return cases recorded anywhere: none (the system has no place for one)");
    }
}
