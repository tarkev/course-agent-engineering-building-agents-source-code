package com.tarkev.ordersupport.returns;

import io.temporal.activity.ActivityInterface;

/** Everything the return flow does outside itself. Each call is retried at least once, so each carries a key. */
@ActivityInterface
public interface ReturnActivities {
    String issueLabel(String caseId, String orderId);

    /** "refunded", or "already_requested" if the order's refund exists (6.03's key). */
    String refund(String caseId, String orderId, String customerId);

    void notifyCustomer(String key, String customerId, String message);

    /** Voids the case's label by its key: the workflow may not know whether the label was issued when it was cancelled. */
    void voidLabel(String caseId);
}
