package com.tarkev.ordersupport.evaluation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.opentelemetry.sdk.trace.SdkTracerProvider;
import java.util.List;
import org.junit.jupiter.api.Test;

class RunRecorderTest {
    @Test
    void assemblesARequestFromTheSpansOfItsTrace() {
        var recorder = new RunRecorder();
        try (var provider = SdkTracerProvider.builder().addSpanProcessor(recorder).build()) {
            var tracer = provider.get("test");
            var request = tracer.spanBuilder("support.request").setAttribute("routing.category", "ORDER_STATUS").startSpan();
            try (var scope = request.makeCurrent()) {
                var assistant = tracer.spanBuilder("assistant.request").startSpan();
                try (var inner = assistant.makeCurrent()) {
                    tracer.spanBuilder("model.call").setAttribute("model.prompt_tokens", 900L).startSpan().end();
                    tracer.spanBuilder("tool.call").setAttribute("tool.name", "get_order_status")
                            .setAttribute("tool.arguments", "{\"orderId\":\"1042\"}").setAttribute("tool.outcome", "ok")
                            .startSpan().end();
                    tracer.spanBuilder("model.call").setAttribute("model.prompt_tokens", 1000L).startSpan().end();
                }
                assistant.setAttribute("assistant.outcome", "answered");
                assistant.end();
            }
            request.end();

            var run = recorder.take(request.getSpanContext().getTraceId());
            assertEquals("ORDER_STATUS", run.category());
            assertEquals(List.of("get_order_status"), run.toolNames());
            assertEquals("{\"orderId\":\"1042\"}", run.tools().getFirst().arguments());
            assertEquals("answered", run.outcome());
            assertEquals(2, run.modelCalls());
            assertEquals(1900, run.promptTokens());
            assertEquals(List.of(), recorder.take(request.getSpanContext().getTraceId()).tools());
        }
    }
}
