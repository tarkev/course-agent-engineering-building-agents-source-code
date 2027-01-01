package com.tarkev.ordersupport.tools;

import com.tarkev.ordersupport.orders.InMemoryOrders;
import java.util.List;
import java.util.Map;

public final class OrderStatusTool {
    public static final ToolSpec SPEC = new ToolSpec("get_order_status",
            "Look up the status and expected delivery date of one of the customer's orders.",
            Map.of("type", "object",
                    "properties", Map.of("orderId", Map.of("type", "string")),
                    "required", List.of("orderId")));

    public record Result(String outcome, String text) {
    }

    private final InMemoryOrders orders;

    public OrderStatusTool(InMemoryOrders orders) {
        this.orders = orders;
    }

    public Result execute(String customerId, Map<String, Object> arguments) {
        String orderId = String.valueOf(arguments.get("orderId"));
        var order = orders.find(orderId);
        if (order.isEmpty() || !order.get().customerId().equals(customerId)) {
            String outcome = order.isEmpty() ? "not_found" : "not_authorized";
            return new Result(outcome, "No order " + orderId + " was found for this customer.");
        }
        return new Result("found", "Order %s: status %s, expected delivery %s."
                .formatted(orderId, order.get().status(), order.get().expectedDelivery()));
    }
}
