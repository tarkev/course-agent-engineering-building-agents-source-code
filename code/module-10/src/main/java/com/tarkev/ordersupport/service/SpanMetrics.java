package com.tarkev.ordersupport.service;

import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SpanProcessor;
import java.time.Duration;

/**
 * Metrics from the trace fields the course already writes, so the core needs no metrics code: every span that ends
 * is counted by the attributes an operator alerts on.
 */
public final class SpanMetrics implements SpanProcessor {
    private final MeterRegistry registry;

    public SpanMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void onEnd(ReadableSpan span) {
        switch (span.getName()) {
            case "model.call", "classification" -> {
                // a call that returned recorded its prompt tokens; one that never returned did not
                Long tokens = span.getAttribute(AttributeKey.longKey("model.prompt_tokens"));
                registry.counter("assistant.model.calls", "caller", span.getName(),
                        "result", tokens == null ? "unavailable" : "ok").increment();
                Long attempts = span.getAttribute(AttributeKey.longKey("model.attempts"));
                registry.counter("assistant.model.retries").increment(attempts == null ? 0 : attempts - 1);
                registry.counter("assistant.model.prompt_tokens").increment(tokens == null ? 0 : tokens);
            }
            case "assistant.request" -> {
                String outcome = span.getAttribute(AttributeKey.stringKey("assistant.outcome"));
                registry.counter("assistant.requests", "outcome", outcome == null ? "none" : outcome).increment();
                String stop = span.getAttribute(AttributeKey.stringKey("budget.stop_reason"));
                if (stop != null) {
                    registry.counter("assistant.budget.stops", "reason", stop).increment();
                }
            }
            case "support.request" -> {
                String source = span.getAttribute(AttributeKey.stringKey("routing.source"));
                registry.counter("assistant.routing", "source", source == null ? "none" : source).increment();
                String category = span.getAttribute(AttributeKey.stringKey("routing.category"));
                registry.timer("assistant.request.duration", "category", category == null ? "none" : category)
                        .record(Duration.ofNanos(span.getLatencyNanos()));
            }
            default -> {
            }
        }
    }

    @Override
    public boolean isEndRequired() {
        return true;
    }

    @Override
    public void onStart(Context parentContext, ReadWriteSpan span) {
    }

    @Override
    public boolean isStartRequired() {
        return false;
    }
}
