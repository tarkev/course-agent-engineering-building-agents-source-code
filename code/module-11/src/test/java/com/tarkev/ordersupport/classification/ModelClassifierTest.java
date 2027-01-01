package com.tarkev.ordersupport.classification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.prompts.Prompt;
import io.opentelemetry.api.trace.TracerProvider;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ModelClassifierTest {
    private final List<ModelRequest> sent = new ArrayList<>();

    private ModelClassifier answering(String json) {
        ModelClient model = request -> {
            sent.add(request);
            return new ModelClient.Reply(new Message("assistant", json, List.of(), null), "fixed", 0, 0, "stop", 0);
        };
        return new ModelClassifier(model, Prompt.load("classify-json", 1), TracerProvider.noop().get("test"));
    }

    @Test
    void sendsTheSchemaAndReturnsTheClassification() {
        var result = answering("{\"category\": \"REFUND\", \"orderId\": \"1042\"}").classify("I was charged twice for order 1042.");
        assertEquals(SupportCategory.REFUND, result.category());
        assertEquals("1042", result.orderId());
        assertTrue(sent.get(0).responseFormat().containsKey("properties"));
    }

    @Test
    void reportsAnInvalidOutcomeAsOther() {
        var result = answering("{\"category\": \"REFUND\", \"orderId\": \"9999\"}").classify("I was charged twice.");
        assertEquals(SupportCategory.OTHER, result.category());
        assertInstanceOf(ClassificationOutcome.Invalid.class, result.outcome());
    }
}
