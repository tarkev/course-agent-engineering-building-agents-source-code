package com.tarkev.ordersupport.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.junit.jupiter.api.Test;

class OllamaResponseContractTest {
    // Recorded from ollama 0.33.2 with gemma4:e2b on 2026-10-24 (lesson 2.05).
    private static final String TOOL_CALL_REPLY = """
            {"model":"gemma4:e2b","created_at":"2026-10-24T10:16:35.1266Z",
             "message":{"role":"assistant","content":"","tool_calls":[{"id":"call_su6emxmo",
               "function":{"index":0,"name":"get_order_status","arguments":{"orderId":"1042"}}}]},
             "done":true,"done_reason":"stop","total_duration":4987745708,"load_duration":4524491667,
             "prompt_eval_count":82,"prompt_eval_duration":165959000,"eval_count":21,"eval_duration":266301000}
            """;

    @Test
    void readsToolCallsTokensStopReasonAndLoadTime() {
        var reply = new OllamaModelClient("http://localhost:1", "gemma4:e2b", 8192).parse(TOOL_CALL_REPLY);

        assertEquals(new ToolCall("get_order_status", Map.of("orderId", "1042")), reply.message().toolCalls().get(0));
        assertEquals(82, reply.promptTokens());
        assertEquals(21, reply.outputTokens());
        assertEquals("stop", reply.stopReason());
        assertEquals(4524, reply.loadMillis());
    }
}
