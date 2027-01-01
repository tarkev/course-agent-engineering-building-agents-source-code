package com.tarkev.ordersupport.returns;

import java.time.Instant;

/**
 * A return, as durable state the assistant owns (8.01). Every field is a fact the case recorded; the order's current
 * status is an observation, read from the store when a step needs it, never kept here.
 */
public record ReturnCase(String caseId, String orderId, String customerId, Status status, String label, Boolean approved,
        int version, Instant updatedAt) {
    public enum Status { REQUESTED, LABEL_SENT, PARCEL_RECEIVED, INSPECTED, REFUNDED, CLOSED }

    public static ReturnCase open(String caseId, String orderId, String customerId, Instant now) {
        return new ReturnCase(caseId, orderId, customerId, Status.REQUESTED, null, null, 0, now);
    }

    ReturnCase next(Status status, String label, Boolean approved, Instant now) {
        return new ReturnCase(caseId, orderId, customerId, status, label, approved, version + 1, now);
    }
}
