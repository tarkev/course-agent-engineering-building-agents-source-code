package com.tarkev.ordersupport.service;

import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;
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
    static final Duration[] TIME_BUCKETS = {Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(3),
            Duration.ofSeconds(5), Duration.ofSeconds(8), Duration.ofSeconds(10), Duration.ofSeconds(12)};

    public SpanMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void onEnd(ReadableSpan span) {
        // labels only from small, fixed sets; customer, order and request ids stay on the spans
        switch (span.getName()) {
            case "model.call", "classification" -> {
                // a call that returned recorded its prompt tokens; one that never returned did not
                Long tokens = span.getAttribute(AttributeKey.longKey("model.prompt_tokens"));
                Long output = span.getAttribute(AttributeKey.longKey("model.output_tokens"));
                var tags = Tags.of("caller", span.getName(), "category", text(span, "routing.category"),
                        "model", text(span, "model.name"), "prompt", text(span, "prompt.id"));
                registry.counter("assistant.model.calls", tags.and("result", tokens == null ? "unavailable" : "ok"))
                        .increment();
                Long attempts = span.getAttribute(AttributeKey.longKey("model.attempts"));
                registry.counter("assistant.model.retries", tags).increment(attempts == null ? 0 : attempts - 1);
                registry.counter("assistant.model.prompt_tokens", tags).increment(tokens == null ? 0 : tokens);
                registry.counter("assistant.model.output_tokens", tags).increment(output == null ? 0 : output);
                Timer.builder("assistant.model.duration").tags(tags).serviceLevelObjectives(TIME_BUCKETS)
                        .register(registry).record(Duration.ofNanos(span.getLatencyNanos()));
            }
            case "assistant.request" -> {
                String category = text(span, "routing.category");
                registry.counter("assistant.requests", "outcome", text(span, "assistant.outcome"), "category", category)
                        .increment();
                String stop = span.getAttribute(AttributeKey.stringKey("budget.stop_reason"));
                if (stop != null) {
                    registry.counter("assistant.budget.stops", "reason", stop).increment();
                }
                Long tokens = span.getAttribute(AttributeKey.longKey("budget.prompt_tokens"));
                DistributionSummary.builder("assistant.request.prompt_tokens").tag("category", category)
                        .serviceLevelObjectives(TOKEN_BUCKETS).register(registry).record(tokens == null ? 0 : tokens);
            }
            case "support.request" -> {
                String category = text(span, "routing.category");
                registry.counter("assistant.routing", "source", text(span, "routing.source")).increment();
                Timer.builder("assistant.request.duration").tag("category", category).serviceLevelObjectives(TIME_BUCKETS)
                        .register(registry).record(Duration.ofNanos(span.getLatencyNanos()));
                Boolean handsOver = span.getAttribute(AttributeKey.booleanKey("answer.hands_over"));
                registry.counter("assistant.answers", "category", category,
                        "hands_over", String.valueOf(Boolean.TRUE.equals(handsOver))).increment();
            }
            case "tool.call" -> {
                // not_offered and invalid_arguments are the model's decisions failing; error is the tool's
                registry.counter("assistant.tool.calls", "tool", text(span, "tool.name"),
                        "outcome", text(span, "tool.outcome")).increment();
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

    /** Prompt tokens per request: buckets at the request types' budgets (docs/budgets.md). */
    static final double[] TOKEN_BUCKETS = {1_000, 1_500, 2_000, 2_500, 3_000, 3_600, 4_000};

    private static String text(ReadableSpan span, String key) {
        String value = span.getAttribute(AttributeKey.stringKey(key));
        return value == null ? "none" : value;
    }
}
