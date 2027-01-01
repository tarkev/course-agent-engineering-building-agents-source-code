package com.tarkev.ordersupport.tools;

import com.tarkev.ordersupport.orders.Order;
import com.tarkev.ordersupport.orders.OrderStatus;
import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

public final class ToolResults {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ToolResults() {
    }

    public static ToolResult of(String outcome, Map<String, Object> fields) {
        var content = new LinkedHashMap<String, Object>();
        content.put("outcome", outcome);
        content.putAll(fields);
        return new ToolResult(outcome, JSON.writeValueAsString(content));
    }

    public static ToolResult message(String outcome, String message) {
        return of(outcome, Map.of("message", message));
    }

    public static Map<String, Object> order(Order order) {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("orderId", order.id());
        fields.put("status", order.status().name());
        fields.put("open", order.status() == OrderStatus.PROCESSING || order.status() == OrderStatus.SHIPPED);
        fields.put("expectedDelivery", order.expectedDelivery().toString());
        if (order.deliveredOn() != null) {
            fields.put("deliveredOn", order.deliveredOn().toString());
        }
        return fields;
    }

    public static String messageOf(ToolResult result) {
        return JSON.readTree(result.content()).path("message").asString("");
    }
}
