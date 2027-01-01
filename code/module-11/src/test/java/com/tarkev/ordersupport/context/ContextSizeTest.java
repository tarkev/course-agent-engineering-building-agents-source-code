package com.tarkev.ordersupport.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.TokenEstimate;
import com.tarkev.ordersupport.model.ToolCall;
import com.tarkev.ordersupport.tools.OrderToolSpecs;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ContextSizeTest {
    @Test
    void splitsAStepIntoItsParts() {
        var messages = List.of(
                Message.system("You are the Order Support Assistant."),
                Message.user("Where is order 1045?"),
                Message.assistant("Order 1045 was delivered on 2026-09-01."),
                Message.user("Which of my open orders arrives first?"),
                new Message("assistant", "", List.of(new ToolCall("list_orders", Map.of())), null),
                Message.toolResult("list_orders", "{\"outcome\":\"found\"}"));

        var size = ContextSize.of(messages, List.of(OrderToolSpecs.LIST_ORDERS));

        assertEquals(TokenEstimate.of(messages.subList(0, 1), List.of()), size.instructions());
        assertEquals(TokenEstimate.of(messages.subList(1, 3), List.of()), size.history());
        assertEquals(TokenEstimate.of(messages.subList(3, 4), List.of()), size.request());
        assertTrue(size.results() > 0 && size.tools() > 0);
        assertEquals(size.instructions() + size.tools() + size.history() + size.request() + size.results(), size.total());
    }
}
