package com.tarkev.ordersupport.tools;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class IdempotencyRecord {
    private static final ToolResult IN_PROGRESS = ToolResults.message("in_progress",
            "This exact request is already being processed. Do not repeat it; tell the customer it is in progress.");

    private final Map<String, ToolResult> results = new ConcurrentHashMap<>();

    /** Empty if the caller may run the operation; otherwise the earlier result, or "in progress". */
    public Optional<ToolResult> reserve(String key) {
        return Optional.ofNullable(results.putIfAbsent(key, IN_PROGRESS));
    }

    public void complete(String key, ToolResult result) {
        results.put(key, result);
    }
}
