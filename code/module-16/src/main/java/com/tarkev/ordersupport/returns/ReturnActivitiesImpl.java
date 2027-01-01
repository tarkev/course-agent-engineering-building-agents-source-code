package com.tarkev.ordersupport.returns;

import com.tarkev.ordersupport.orders.OrderStore;
import com.tarkev.ordersupport.refunds.RefundPolicy;
import com.tarkev.ordersupport.refunds.RefundRequest;
import com.tarkev.ordersupport.refunds.RefundRequests;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import java.util.function.Supplier;

/** The return flow's side effects, each traced and keyed. */
public final class ReturnActivitiesImpl implements ReturnActivities {
    private final Carrier carrier;
    private final OrderStore orders;
    private final RefundRequests refunds;
    private final Notifications notifications;
    private final Tracer tracer;

    public ReturnActivitiesImpl(Carrier carrier, OrderStore orders, RefundRequests refunds, Notifications notifications,
            Tracer tracer) {
        this.carrier = carrier;
        this.orders = orders;
        this.refunds = refunds;
        this.notifications = notifications;
        this.tracer = tracer;
    }

    @Override
    public String issueLabel(String caseId, String orderId) {
        return traced("issue_label", caseId, () -> carrier.issueLabel(caseId + ":label", orderId));
    }

    @Override
    public String refund(String caseId, String orderId, String customerId) {
        return traced("refund", caseId, () -> {
            var order = orders.find(orderId).filter(o -> o.customerId().equals(customerId)).orElseThrow();
            var earlier = refunds.addIfFirst(new RefundRequest(caseId + ":refund", orderId, customerId, order.totalCents(),
                    "Return " + caseId + " received and approved", RefundPolicy.Decision.APPROVED));
            return earlier.isPresent() ? "already_requested" : "refunded";
        });
    }

    @Override
    public void notifyCustomer(String key, String customerId, String message) {
        traced("notify", key, () -> {
            notifications.send(key, customerId, message);
            return "sent";
        });
    }

    private <T> T traced(String activity, String caseId, Supplier<T> work) {
        Span span = tracer.spanBuilder("return.activity").setAttribute("activity.name", activity)
                .setAttribute("return.case_id", caseId).startSpan();
        try (var ignored = span.makeCurrent()) {
            T result = work.get();
            span.setAttribute("activity.outcome", String.valueOf(result));
            return result;
        } catch (RuntimeException e) {
            span.recordException(e);
            span.setStatus(StatusCode.ERROR);
            throw e;
        } finally {
            span.end();
        }
    }

    @Override
    public void voidLabel(String caseId) {
        traced("void_label", caseId, () -> {
            carrier.voidLabel(caseId + ":label");
            return "voided";
        });
    }
}
