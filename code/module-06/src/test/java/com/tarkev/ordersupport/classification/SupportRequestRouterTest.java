package com.tarkev.ordersupport.classification;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.prompts.Prompt;
import io.opentelemetry.api.trace.TracerProvider;
import java.io.UncheckedIOException;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

class SupportRequestRouterTest {
    private static SupportRequestRouter router(ModelClient model) {
        var tracer = TracerProvider.noop().get("test");
        return new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer), tracer);
    }

    private static ModelClient answering(String json) {
        return request -> new ModelClient.Reply(new Message("assistant", json, List.of(), null), "fixed", 0, 0, "stop", 0);
    }

    @Test
    void usesAValidModelClassification() {
        var route = router(answering("{\"category\": \"CANCELLATION\", \"orderId\": \"1043\"}"))
                .route("I don't want order 1043 anymore.");
        assertEquals(new SupportRequestRouter.Route(SupportCategory.CANCELLATION, "1043", SupportRequestRouter.Source.MODEL), route);
    }

    @Test
    void fallsBackToMatchingRulesWhenTheModelOutputIsInvalid() {
        var route = router(answering("{\"category\": \"REFUND\", \"orderId\": \"4242\"}")).route("Please refund order 1042.");
        assertEquals(new SupportRequestRouter.Route(SupportCategory.REFUND, null, SupportRequestRouter.Source.RULES), route);
    }

    @Test
    void sendsToAPersonWhenTheModelIsDownAndNoRuleMatches() {
        ModelClient down = request -> {
            throw new UncheckedIOException("connection refused", new IOException());
        };
        var route = router(down).route("I don't want order 1043 anymore.");
        assertEquals(SupportRequestRouter.Source.PERSON, route.source());
    }
}
