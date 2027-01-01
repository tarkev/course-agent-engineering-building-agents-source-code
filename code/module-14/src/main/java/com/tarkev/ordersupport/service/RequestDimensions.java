package com.tarkev.ordersupport.service;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SpanProcessor;
import java.util.List;

/** A request's dimensions, copied from each span to its children as they start: any span can be grouped by them. */
public final class RequestDimensions implements SpanProcessor {
    static final List<AttributeKey<String>> COPIED = List.of(AttributeKey.stringKey("routing.category"),
            AttributeKey.stringKey("customer.id"), AttributeKey.stringKey("caller.subject"), AttributeKey.stringKey("caller.role"));

    @Override
    public void onStart(Context parentContext, ReadWriteSpan span) {
        if (Span.fromContext(parentContext) instanceof ReadableSpan parent) {
            for (AttributeKey<String> key : COPIED) {
                String value = parent.getAttribute(key);
                if (value != null) {
                    span.setAttribute(key, value);
                }
            }
        }
    }

    @Override
    public boolean isStartRequired() {
        return true;
    }

    @Override
    public void onEnd(ReadableSpan span) {
    }

    @Override
    public boolean isEndRequired() {
        return false;
    }
}
