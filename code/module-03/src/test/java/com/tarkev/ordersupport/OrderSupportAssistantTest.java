package com.tarkev.ordersupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.ToolCall;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.tools.OrderStatusTool;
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
        assertEquals(List.of("model.call", "tool.call", "model.call", "assistant.request"),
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
        model.replies.add(toolCall("1042"));
        model.replies.add(text("It is expected on 2026-10-27."));
        var conversation = new Conversation(OrderSupportAssistant.HISTORY_TOKEN_BUDGET);

        assistant.answer("C-100", conversation, "Where is my order 1042?");
        assistant.answer("C-100", conversation, "And when will it arrive?");

        var secondTurn = model.received.get(2);
        assertEquals(List.of("system", "user", "assistant", "user"),
                secondTurn.stream().map(Message::role).toList());
        assertEquals("Your order 1042 has shipped.", secondTurn.get(2).content());
    }

    @Test
    void handsOverWhenTheAnswerStatesADateNoToolReturned() {
        model.replies.add(toolCall("1043"));
        model.replies.add(text("Your order 1043 will arrive on 2026-10-30."));

        var answer = assistant.answer("C-100", "When will order 1043 arrive?");

        assertEquals(OrderSupportAssistant.HANDOVER, answer.text());
    }

    @Test
    void handsOverWhenTheModelStillWantsAToolAfterOneRound() {
        model.replies.add(toolCall("1042"));
        model.replies.add(toolCall("1043"));

        var answer = assistant.answer("C-100", "Cancel my most recent order.");

        assertEquals(OrderSupportAssistant.HANDOVER, answer.text());
    }
}
