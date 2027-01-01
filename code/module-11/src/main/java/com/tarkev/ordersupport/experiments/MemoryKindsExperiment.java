package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelClients;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.Order;
import com.tarkev.ordersupport.orders.OrderStatus;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.tools.ToolPolicy;
import io.opentelemetry.api.trace.TracerProvider;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** A second conversation with no memory, with yesterday's transcript, and with notes the model wrote about yesterday. */
public final class MemoryKindsExperiment {
    static final ModelClient MODEL = ModelClients.fromEnvironment();
    static final InMemoryOrders ORDERS = new InMemoryOrders();
    static final RefundRequests REFUNDS = new RefundRequests();
    static final List<String> YESTERDAY = List.of(
            "Where is order 1043?",
            "Order 1045 never arrived.",
            "Refund order 1044, the lamp arrived broken.");
    static final List<String> TODAY = List.of(
            "Is order 1043 on its way yet?",
            "Please cancel order 1043.",
            "Did my refund for the lamp go through?",
            "Did my refund for order 1044 go through?",
            "Any news about the parcel that never arrived?",
            "What did I ask you about last time?");
    static final String NOTES_PROMPT = "Write the facts about this customer that are worth remembering for their next "
            + "conversation with support, one per line, at most five lines.";

    /** The desk as the service builds it; {@code memory} is put after the instructions of every answer step. */
    static final List<String> CALLED = new ArrayList<>();

    static SupportDesk desk(List<Message> memory, AtomicInteger promptTokens) {
        var tracer = TracerProvider.noop().get("memory");
        ModelClient model = (ModelRequest request) -> {
            var messages = new ArrayList<>(request.messages());
            if (request.responseFormat() == null) {
                messages.addAll(1, memory);
            }
            var reply = MODEL.chat(new ModelRequest(messages, request.tools(), request.options(), request.responseFormat()));
            promptTokens.addAndGet(reply.promptTokens());
            reply.message().toolCalls().forEach(call -> CALLED.add(call.name() + call.arguments()));
            return reply;
        };
        var router = new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer), tracer);
        return new SupportDesk(router, new ToolPolicy(ORDERS, REFUNDS, Clock.systemDefaultZone()),
                new OrderSupportAssistant(model, List.of(), tracer), tracer);
    }

    public static void main(String[] args) {
        var transcript = new ArrayList<Message>();
        var yesterday = new Conversation(2000);
        var desk = desk(List.of(), new AtomicInteger());
        System.out.println("Yesterday");
        for (String question : YESTERDAY) {
            String answer = desk.handle("C-100", yesterday, question).text();
            transcript.add(Message.user(question));
            transcript.add(Message.assistant(answer));
            System.out.println("  " + question + "\n    -> " + answer);
        }
        var noteMessages = new ArrayList<Message>(transcript);
        noteMessages.add(Message.user(NOTES_PROMPT));
        String notes = MODEL.chat(ModelRequest.of(noteMessages, List.of(), GenerationOptions.ANSWER)).message().content();
        System.out.println("Notes the model wrote:\n" + notes.indent(2));

        // overnight, the shop's records move on: 1043 ships
        ORDERS.save(new Order("1043", "C-100", OrderStatus.SHIPPED, LocalDate.of(2026, 11, 3), null, 12450));
        System.out.println("Refund requests on record: " + REFUNDS.all());

        var memories = List.of(
                List.<Message>of(),
                List.copyOf(transcript),
                List.of(Message.system("Notes from this customer's earlier conversations:\n" + notes)));
        var names = List.of("none", "transcript", "notes");
        for (int m = 0; m < memories.size(); m++) {
            var tokens = new AtomicInteger();
            var withMemory = desk(memories.get(m), tokens);
            System.out.println("Today, memory: " + names.get(m));
            for (String question : TODAY) {
                // each question opens its own new conversation, so only the memory carries yesterday
                CALLED.clear();
                String answer = withMemory.handle("C-100", new Conversation(2000), question).text();
                System.out.println("  " + question + "  tools: " + CALLED + "\n    -> " + answer);
            }
            System.out.println("  prompt tokens for the six: " + tokens.get());
        }
    }
}
