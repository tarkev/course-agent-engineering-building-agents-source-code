package com.tarkev.ordersupport.refunds;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Refund requests, at most one per order: a refund pays the order's total, so a second one is always a duplicate. */
public final class RefundRequests {
    private final Map<String, RefundRequest> byOrder = new ConcurrentHashMap<>();

    /** Records the request unless the order already has one; returns the earlier request if it does. Atomic. */
    public Optional<RefundRequest> addIfFirst(RefundRequest request) {
        return Optional.ofNullable(byOrder.putIfAbsent(request.orderId(), request));
    }

    public List<RefundRequest> all() {
        return List.copyOf(byOrder.values());
    }
}
