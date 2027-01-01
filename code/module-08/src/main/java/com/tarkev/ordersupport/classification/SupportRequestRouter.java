package com.tarkev.ordersupport.classification;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import java.util.UUID;

public final class SupportRequestRouter {
    public enum Source { MODEL, RULES, PERSON }

    public record Route(SupportCategory category, String orderId, Source source) {
    }

    private final ModelClassifier model;
    private final RuleBasedClassifier rules = new RuleBasedClassifier();
    private final Tracer tracer;

    public SupportRequestRouter(ModelClassifier model, Tracer tracer) {
        this.model = model;
        this.tracer = tracer;
    }

    public Route route(String message) {
        return route(UUID.randomUUID().toString(), message);
    }

    public Route route(String requestId, String message) {
        Span span = tracer.spanBuilder("routing").setAttribute("request.id", requestId).startSpan();
        try (Scope ignored = span.makeCurrent()) {
            Route route = decide(message, span);
            span.setAttribute("routing.source", route.source().name());
            span.setAttribute("routing.category", route.category().name());
            return route;
        } finally {
            span.end();
        }
    }

    private Route decide(String message, Span span) {
        try {
            var result = model.classify(message);
            if (result.outcome() instanceof ClassificationOutcome.Valid valid) {
                return new Route(valid.classification().category(), valid.classification().orderId(), Source.MODEL);
            }
        } catch (RuntimeException e) {
            span.recordException(e);
            span.setStatus(StatusCode.ERROR, "model unavailable; using fallback");
        }
        SupportCategory byRules = rules.classify(message);
        return byRules == SupportCategory.OTHER
                ? new Route(SupportCategory.OTHER, null, Source.PERSON)
                : new Route(byRules, null, Source.RULES);
    }
}
