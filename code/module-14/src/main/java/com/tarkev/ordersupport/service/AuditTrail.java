package com.tarkev.ordersupport.service;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SpanProcessor;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The audit trail, written from the spans as they end (14.05): every write a tool made, and every call to a staff
 * endpoint or refused at the door, with the authenticated actor, the customer it was for, and the trace to read.
 */
public final class AuditTrail implements SpanProcessor {
    static final Set<String> WRITES = Set.of("cancel_order", "request_refund");
    static final Pattern ORDER = Pattern.compile("orderId=(\\w+)");
    private static final Logger LOG = LoggerFactory.getLogger(AuditTrail.class);
    private final JdbcClient jdbc;

    public AuditTrail(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void onEnd(ReadableSpan span) {
        String name = span.getName();
        if (name.equals("tool.call") && WRITES.contains(text(span, "tool.name"))) {
            var order = ORDER.matcher(String.valueOf(text(span, "tool.arguments")));
            record(span, text(span, "customer.id"), "tool " + text(span, "tool.name"), order.find() ? order.group(1) : null,
                    text(span, "tool.outcome"));
        } else if (name.startsWith("http ")) {
            String status = text(span, "status");
            boolean staff = text(span, "caller.role") != null && !"customer".equals(text(span, "caller.role"));
            if (staff || "401".equals(status) || "403".equals(status)) {
                record(span, null, text(span, "method") + " " + text(span, "uri"), text(span, "http.url"), status);
            }
        }
    }

    /** The action has already happened when its span ends: a row that cannot be written is logged, not thrown. */
    private void record(ReadableSpan span, String onBehalfOf, String action, String target, String outcome) {
        String traceId = span.getSpanContext().getTraceId();
        try {
            jdbc.sql("""
                            insert into audit_event (actor, role, on_behalf_of, action, target, outcome, trace_id)
                            values (?, ?, ?, ?, ?, ?, ?)""")
                    .params(text(span, "caller.subject"), text(span, "caller.role"), onBehalfOf, action, target,
                            outcome == null ? "unknown" : outcome, traceId)
                    .update();
        } catch (RuntimeException e) {
            LOG.error("audit row lost: {} {} {} trace {}: {}", action, target, outcome, traceId, e.getMessage());
        }
    }

    private static String text(ReadableSpan span, String key) {
        return span.getAttribute(AttributeKey.stringKey(key));
    }

    @Override
    public void onStart(Context parentContext, ReadWriteSpan span) {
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
