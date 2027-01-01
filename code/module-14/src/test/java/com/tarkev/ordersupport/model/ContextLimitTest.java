package com.tarkev.ordersupport.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tarkev.ordersupport.tools.OrderStatusTool;
import java.util.List;
import org.junit.jupiter.api.Test;

class ContextLimitTest {
    private final OllamaModelClient client = new OllamaModelClient("http://localhost:1", "gemma4:e2b", 8192);

    @Test
    void refusesAPromptThatDoesNotFitBeforeSendingIt() {
        var thread = "Line of a quoted email thread. ".repeat(1500);
        var overflow = assertThrows(ContextOverflow.class,
                () -> client.chat(List.of(Message.user(thread)), List.of(OrderStatusTool.SPEC)));
        assertEquals(8192, overflow.contextLength());
        assertTrue(overflow.estimatedTokens() > 8192 - 1024);
    }

    @Test
    void estimatesHighForTheSampleMessages() {
        // 'Where is my order 1042?' is 10 tokens for gemma4:e2b (measured in 2.02).
        assertTrue(TokenEstimate.of(List.of(Message.user("Where is my order 1042?")), List.of()) >= 10);
    }
}
