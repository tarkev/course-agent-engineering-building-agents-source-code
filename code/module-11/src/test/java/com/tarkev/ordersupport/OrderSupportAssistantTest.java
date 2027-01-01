package com.tarkev.ordersupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.tarkev.ordersupport.agent.RequestBudgets;
import com.tarkev.ordersupport.classification.SupportCategory;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.ModelUnavailable;
import com.tarkev.ordersupport.model.ToolCall;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.OrderStatus;
import com.tarkev.ordersupport.tools.CancelOrderTool;
import com.tarkev.ordersupport.tools.OrderStatusTool;
import com.tarkev.ordersupport.tools.Tool;
import com.tarkev.ordersupport.tools.ToolSpec;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderSupportAssistantTest {
    private final InMemorySpanExporter spans = InMemorySpanExporter.create();
    private final ScriptedModel model = new ScriptedModel();
    private final OrderSupportAssistant assistant = new OrderSupportAssistant(model,
            List.of(new OrderStatusTool(new InMemoryOrders())),
            SdkTracerProvider.builder().addSpanProcessor(SimpleSpanProcessor.create(spans)).build().get("test"));

    @Test
    void looksUpTheOrderThroughTheTool() {
        model.replies.add(toolCall("1042"));
        model.replies.add(text("Your order 1042 has shipped."));

        var answer = assistant.answer("C-100", "Where is my order 1042?");

        assertEquals("Your order 1042 has shipped.", answer.text());
        assertEquals("{\"outcome\":\"found\",\"orderId\":\"1042\",\"status\":\"SHIPPED\",\"open\":true,"
                + "\"expectedDelivery\":\"2026-10-27\"}", model.lastToolResult());
        assertEquals(List.of("model.call", "tool.call", "agent.step", "model.call", "agent.step", "assistant.request"),
                spans.getFinishedSpanItems().stream().map(SpanData::getName).toList());
    }

    @Test
    void neverShowsAnotherCustomersOrder() {
        model.replies.add(toolCall("2001"));
        model.replies.add(text("I could not find that order."));

        assistant.answer("C-100", "Where is order 2001?");

        assertFalse(model.lastToolResult().contains("DELIVERED"));
        assertEquals("not_authorized", spans.getFinishedSpanItems().get(1).getAttributes()
                .get(AttributeKey.stringKey("tool.outcome")));
    }

    private static ModelClient.Reply toolCall(String orderId) {
        var call = new ToolCall("get_order_status", Map.of("orderId", orderId));
        return new ModelClient.Reply(new Message("assistant", "", List.of(call), null), "scripted", 0, 0, "stop", 0);
    }

    private static ModelClient.Reply text(String content) {
        return new ModelClient.Reply(new Message("assistant", content, List.of(), null), "scripted", 0, 0, "stop", 0);
    }

    static final class ScriptedModel implements ModelClient {
        final ArrayDeque<Reply> replies = new ArrayDeque<>();
        final List<List<Message>> received = new ArrayList<>();

        @Override
        public Reply chat(ModelRequest request) {
            received.add(request.messages());
            return replies.removeFirst();
        }

        String lastToolResult() {
            return received.getLast().getLast().content();
        }
    }

    @Test
    void sendsEarlierTurnsAsTextOnly() {
        model.replies.add(toolCall("1042"));
        model.replies.add(text("Your order 1042 has shipped."));
        model.replies.add(text("It is expected on 2026-10-27."));
        var conversation = new Conversation(OrderSupportAssistant.HISTORY_TOKEN_BUDGET);

        assistant.answer("C-100", conversation, "Where is my order 1042?");
        var answer = assistant.answer("C-100", conversation, "And when will it arrive?");

        var secondTurn = model.received.get(2);
        assertEquals(List.of("system", "user", "assistant", "user", "assistant", "tool"),
                secondTurn.stream().map(Message::role).toList());
        assertEquals("Your order 1042 has shipped.", secondTurn.get(2).content());
        assertTrue(secondTurn.get(5).content().contains("\"expectedDelivery\":\"2026-10-27\""), "looked up again, not remembered");
        assertEquals("It is expected on 2026-10-27.", answer.text());
    }

    @Test
    void handsOverWhenTheAnswerStatesADateNoToolReturned() {
        model.replies.add(toolCall("1043"));
        model.replies.add(text("Your order 1043 will arrive on 2026-10-30."));

        var answer = assistant.answer("C-100", "When will order 1043 arrive?");

        assertEquals(OrderSupportAssistant.HANDOVER, answer.text());
    }

    @Test
    void keepsGoingUntilTheModelAnswers() {
        model.replies.add(toolCall("1042"));
        model.replies.add(toolCall("1043"));
        model.replies.add(text("Order 1042 has shipped; order 1043 is being prepared."));

        var answer = assistant.answer("C-100", "Where are orders 1042 and 1043?");

        assertEquals("Order 1042 has shipped; order 1043 is being prepared.", answer.text());
        assertEquals(3, model.received.size());
    }

    @Test
    void answersFromTheWriteResultWhenTheModelSaysNothingAfterActing() {
        var orders = new InMemoryOrders();
        var cancelling = new OrderSupportAssistant(model, List.of(new CancelOrderTool(orders)),
                SdkTracerProvider.builder().build().get("test"));
        var cancel = new ToolCall("cancel_order", Map.of("orderId", "1043"));
        model.replies.add(new ModelClient.Reply(new Message("assistant", "Let me cancel that.", List.of(cancel), null),
                "scripted", 0, 0, "stop", 0));
        model.replies.add(text(""));

        var answer = cancelling.answer("C-100", "Cancel order 1043.");

        assertEquals("Order 1043 has been cancelled.", answer.text());
    }

    @Test
    void stopsAtTheStepLimitWhenTheModelNeverAnswers() {
        for (String id : List.of("1042", "1043", "1044", "1045", "2001")) {
            model.replies.add(toolCall(id));
        }

        var answer = assistant.answer("C-100", "Where are all my orders?");

        assertEquals(OrderSupportAssistant.STOPPED, answer.text());
        assertEquals(OrderSupportAssistant.BUDGET.maxSteps(), model.received.size());
    }

    @Test
    void stopsWhenTheModelRepeatsACall() {
        model.replies.add(toolCall("1042"));
        model.replies.add(toolCall("1042"));

        var answer = assistant.answer("C-100", "Where is my order 1042?");

        assertEquals(OrderSupportAssistant.STOPPED, answer.text());
        assertEquals(2, model.received.size());
    }

    @Test
    void proposesInsteadOfCancellingAnInferredOrderAndCancelsOnConfirmation() {
        var orders = new InMemoryOrders();
        var cancelling = new OrderSupportAssistant(model, List.of(new CancelOrderTool(orders)),
                SdkTracerProvider.builder().build().get("test"));
        var cancel = new ToolCall("cancel_order", Map.of("orderId", "1043"));
        var conversation = new Conversation(OrderSupportAssistant.HISTORY_TOKEN_BUDGET);
        model.replies.add(new ModelClient.Reply(new Message("assistant", "", List.of(cancel), null), "scripted", 0, 0, "stop", 0));

        var proposal = cancelling.answer("C-100", conversation, "Cancel my most recent order.");

        assertTrue(proposal.text().contains("Cancel order 1043."));
        assertEquals(OrderStatus.PROCESSING, orders.find("1043").orElseThrow().status());

        model.replies.add(new ModelClient.Reply(new Message("assistant", "", List.of(cancel), null), "scripted", 0, 0, "stop", 0));
        model.replies.add(text(""));
        var done = cancelling.answer("C-100", conversation, "Cancel order 1043.");

        assertEquals("Order 1043 has been cancelled.", done.text());
    }

    @Test
    void aModelThatIsGoneHandsOverAndReportsWhatWasDone() {
        var orders = new InMemoryOrders();
        var replies = new ArrayDeque<ModelClient.Reply>(List.of(new ModelClient.Reply(new Message("assistant", "",
                List.of(new ToolCall("cancel_order", Map.of("orderId", "1043"))), null), "scripted", 0, 0, "stop", 0)));
        ModelClient failing = request -> {
            if (replies.isEmpty()) {
                throw new ModelUnavailable("unreachable", null);
            }
            return replies.removeFirst();
        };
        var withCancel = new OrderSupportAssistant(failing, List.of(new CancelOrderTool(orders)),
                SdkTracerProvider.builder().build().get("test"));

        assertEquals("Order 1043 has been cancelled.", withCancel.answer("C-100", "Cancel order 1043.").text());
        assertEquals(OrderStatus.CANCELLED, orders.find("1043").orElseThrow().status());
        assertEquals(OrderSupportAssistant.HANDOVER, withCancel.answer("C-100", "Where is order 1042?").text());
    }

    @Test
    void withTheModelGoneCodeAnswersAStatusQuestionFromTheStore() {
        ModelClient gone = request -> {
            throw new ModelUnavailable("unreachable", null);
        };
        var tools = List.<Tool>of(new OrderStatusTool(new InMemoryOrders()));
        var degraded = new OrderSupportAssistant(gone, tools, SdkTracerProvider.builder().build().get("test"));
        var status = RequestBudgets.forCategory(SupportCategory.ORDER_STATUS);
        var cancellation = RequestBudgets.forCategory(SupportCategory.CANCELLATION);

        assertTrue(degraded.answer("C-100", new Conversation(2000), "Where is my order 1042?", tools, status).text()
                .startsWith("Order 1042 has shipped, expected on 2026-10-27."));
        assertEquals(OrderSupportAssistant.HANDOVER,
                degraded.answer("C-100", new Conversation(2000), "Cancel order 1043.", tools, cancellation).text());
    }
}
