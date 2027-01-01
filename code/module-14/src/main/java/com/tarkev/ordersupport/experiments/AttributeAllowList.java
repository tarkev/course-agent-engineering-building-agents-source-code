package com.tarkev.ordersupport.experiments;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.data.DelegatingSpanData;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** An exporter that lets out only what code wrote: listed attributes, and of tool arguments only ids and codes. */
public final class AttributeAllowList implements SpanExporter {
    /** Values from closed sets, counts, and the ids of the shop's own records. */
    static final Set<String> KEPT = Set.of("customer.id", "routing.category", "routing.source", "answer.hands_over",
            "context.redactions", "prompt.id", "classification.outcome", "model.name", "model.prompt_tokens",
            "model.output_tokens", "model.attempts", "model.idle_ms", "model.stop_reason", "model.unavailable_reason",
            "assistant.outcome", "assistant.unbacked_facts", "agent.step", "agent.steps", "agent.decision",
            "budget.stop_reason", "budget.prompt_tokens", "budget.tool_calls", "context.order_in_focus",
            "context.policy_prefetched", "tool.name", "tool.outcome", "tool.attempts", "retrieval.results",
            "retrieval.top_score", "policy.sections", "conversation.turns_loaded", "refund.problem", "refund.decision");
    /** Attributes that hold a tool call: only these arguments keep their values, the rest only their length. */
    static final Set<String> CALLS = Set.of("tool.arguments", "agent.proposed");
    static final Set<String> ARGUMENT_VALUES = Set.of("orderId", "problem");
    private static final Pattern ARGUMENT = Pattern.compile("(\\w+)=(.*?)(?=, \\w+=|}$)");

    private final SpanExporter delegate;

    public AttributeAllowList(SpanExporter delegate) {
        this.delegate = delegate;
    }

    @Override
    public CompletableResultCode export(Collection<SpanData> spans) {
        var filtered = new ArrayList<SpanData>();
        for (SpanData span : spans) {
            AttributesBuilder kept = Attributes.builder();
            span.getAttributes().forEach((key, value) -> {
                if (KEPT.contains(key.getKey())) {
                    kept.put(AttributeKey.stringKey(key.getKey()), String.valueOf(value));
                } else if (CALLS.contains(key.getKey())) {
                    kept.put(AttributeKey.stringKey(key.getKey()), arguments(String.valueOf(value)));
                }
            });
            // event names are code's ("model.attempt_failed: timeout"); their attributes may quote an exception
            List<EventData> events = span.getEvents().stream()
                    .map(e -> EventData.create(e.getEpochNanos(), e.getName(), Attributes.empty())).toList();
            Attributes attributes = kept.build();
            filtered.add(new DelegatingSpanData(span) {
                @Override
                public Attributes getAttributes() {
                    return attributes;
                }

                @Override
                public int getTotalAttributeCount() {
                    return attributes.size();
                }

                @Override
                public List<EventData> getEvents() {
                    return events;
                }
            });
        }
        return delegate.export(filtered);
    }

    /** "{orderId=1044, reason=the lamp ...}" becomes "{orderId=1044, reason=<41 chars>}". */
    static String arguments(String call) {
        var matcher = ARGUMENT.matcher(call);
        var out = new StringBuilder(call.substring(0, call.indexOf('{') + 1));
        while (matcher.find()) {
            out.append(out.charAt(out.length() - 1) == '{' ? "" : ", ").append(matcher.group(1)).append('=')
                    .append(ARGUMENT_VALUES.contains(matcher.group(1)) ? matcher.group(2)
                            : "<" + matcher.group(2).length() + " chars>");
        }
        return out.append('}').toString();
    }

    @Override
    public CompletableResultCode flush() {
        return delegate.flush();
    }

    @Override
    public CompletableResultCode shutdown() {
        return delegate.shutdown();
    }
}
