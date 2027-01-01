package com.tarkev.ordersupport.returns;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** A stand-in for the carrier's label service that honours the key, as the real one must. */
public final class InMemoryCarrier implements Carrier {
    private final Map<String, String> labels = new ConcurrentHashMap<>();

    @Override
    public String issueLabel(String key, String orderId) {
        return labels.computeIfAbsent(key, k -> "LBL-" + orderId + "-" + (labels.size() + 1));
    }

    public int labelsIssued() {
        return labels.size();
    }
}
