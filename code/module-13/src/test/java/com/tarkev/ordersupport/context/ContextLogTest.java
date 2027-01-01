package com.tarkev.ordersupport.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.tools.OrderToolSpecs;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import java.util.List;
import org.junit.jupiter.api.Test;

class ContextLogTest {
    private final Tracer tracer = SdkTracerProvider.builder()
            .addSpanProcessor(SimpleSpanProcessor.create(InMemorySpanExporter.create())).build().get("test");
    private final ModelClient answering = request -> new ModelClient.Reply(Message.assistant("Order 1042 has shipped."),
            "scripted", 120, 8, "stop", 0);

    private String request(ModelClient model, String question) {
        var span = tracer.spanBuilder("assistant.request").startSpan();
        try (var ignored = span.makeCurrent()) {
            model.chat(List.of(Message.system("You are the Order Support Assistant."), Message.user(question)),
                    List.of(OrderToolSpecs.GET_ORDER_STATUS));
            return span.getSpanContext().getTraceId();
        } finally {
            span.end();
        }
    }

    @Test
    void keepsEachRequestsCallsUnderItsTraceForTheLastRequestsOnly() {
        var log = new ContextLog(2);
        var model = log.recording(answering);
        String first = request(model, "Where is order 1042?");
        request(model, "Two?");
        String third = request(model, "Three?");

        assertEquals(List.of(), log.callsOf(first));
        var calls = log.callsOf(third);
        assertEquals(List.of("get_order_status"), calls.getFirst().tools());
        String view = ContextView.render(calls);
        assertTrue(view.contains("request        ") && view.contains("reply               assistant: Order 1042"), view);
    }
}
