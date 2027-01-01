package com.tarkev.ordersupport.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LangChain4jModelClientTest {
    @Test
    void eachToolResultRefersToTheCallItAnswers() {
        var messages = LangChain4jModelClient.toLangChain4j(List.of(
                Message.system("You are the Order Support Assistant."),
                Message.user("Where are orders 1042 and 1043?"),
                new Message("assistant", "", List.of(new ToolCall("get_order_status", Map.of("orderId", "1042")),
                        new ToolCall("get_order_status", Map.of("orderId", "1043"))), null),
                Message.toolResult("get_order_status", "{\"orderId\":\"1042\"}"),
                Message.toolResult("get_order_status", "{\"orderId\":\"1043\"}")));

        var calls = ((AiMessage) messages.get(2)).toolExecutionRequests();
        assertEquals(calls.get(0).id(), ((ToolExecutionResultMessage) messages.get(3)).id());
        assertEquals(calls.get(1).id(), ((ToolExecutionResultMessage) messages.get(4)).id());
        assertEquals("{\"orderId\":\"1043\"}", calls.get(1).arguments());
    }

    @Test
    void aToolResultWithoutACallIsRefused() {
        assertThrows(IllegalStateException.class, () -> LangChain4jModelClient.toLangChain4j(
                List.of(Message.user("Hi"), Message.toolResult("get_order_status", "{}"))));
    }
}
