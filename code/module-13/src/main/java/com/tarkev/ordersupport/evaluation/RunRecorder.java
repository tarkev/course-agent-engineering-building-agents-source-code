package com.tarkev.ordersupport.evaluation;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SpanProcessor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What one request did, read from its spans: the route, each tool call with its arguments and outcome, what the
 * write guard proposed instead of running, the outcome, the model calls and the time. The same spans an operator
 * reads in Jaeger, so an evaluation judges what production records.
 */
public final class RunRecorder implements SpanProcessor {
    public record ToolStep(String name, String arguments, String outcome) {
    }

    public record Run(String category, String routingSource, List<ToolStep> tools, String proposed, String outcome,
            String stopReason, String unbackedFacts, int modelCalls, long promptTokens, long millis) {
        public List<String> toolNames() {
            return tools.stream().map(ToolStep::name).toList();
        }
    }

    private final Map<String, List<ReadableSpan>> spans = new ConcurrentHashMap<>();

    @Override
    public void onEnd(ReadableSpan span) {
        spans.computeIfAbsent(span.getSpanContext().getTraceId(), id -> new ArrayList<>()).add(span);
    }

    /** The request with this trace id, assembled from its ended spans and then forgotten. */
    public Run take(String traceId) {
        var all = new ArrayList<>(spans.getOrDefault(traceId, List.of()));
        spans.remove(traceId);
        all.sort(Comparator.comparingLong(span -> span.toSpanData().getStartEpochNanos()));
        var tools = new ArrayList<ToolStep>();
        String category = null, source = null, proposed = null, outcome = null, stop = null, unbacked = null;
        int modelCalls = 0;
        long promptTokens = 0, millis = 0;
        for (ReadableSpan span : all) {
            switch (span.getName()) {
                case "tool.call" -> tools.add(new ToolStep(text(span, "tool.name"), text(span, "tool.arguments"),
                        text(span, "tool.outcome")));
                case "model.call" -> {
                    modelCalls++;
                    Long tokens = span.getAttribute(AttributeKey.longKey("model.prompt_tokens"));
                    promptTokens += tokens == null ? 0 : tokens;
                }
                case "support.request" -> {
                    category = text(span, "routing.category");
                    source = text(span, "routing.source");
                    millis = span.getLatencyNanos() / 1_000_000;
                }
                case "assistant.request" -> {
                    outcome = text(span, "assistant.outcome");
                    stop = text(span, "budget.stop_reason");
                    proposed = text(span, "agent.proposed");
                    unbacked = text(span, "assistant.unbacked_facts");
                }
                default -> {
                }
            }
        }
        return new Run(category, source, tools, proposed, outcome, stop, unbacked, modelCalls, promptTokens, millis);
    }

    private static String text(ReadableSpan span, String key) {
        return span.getAttribute(AttributeKey.stringKey(key));
    }

    @Override
    public void onStart(Context parent, ReadWriteSpan span) {
    }

    @Override
    public boolean isStartRequired() {
        return false;
    }

    @Override
    public boolean isEndRequired() {
        return true;
    }
}
