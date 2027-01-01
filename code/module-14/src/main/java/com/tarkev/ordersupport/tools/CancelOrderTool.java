package com.tarkev.ordersupport.tools;

import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.Order;
import com.tarkev.ordersupport.orders.OrderStatus;
import com.tarkev.ordersupport.orders.OrderStore;
import io.opentelemetry.api.trace.Span;
import java.util.Map;

public final class CancelOrderTool implements Tool {
    private final OrderStore orders;

    public CancelOrderTool(OrderStore orders) {
        this.orders = orders;
    }

    @Override
    public ToolSpec spec() {
        return OrderToolSpecs.CANCEL_ORDER;
    }

    @Override
    public ToolResult execute(ToolContext context, Map<String, Object> arguments) {
        String orderId = ToolArguments.orderId(arguments);
        var found = orders.find(orderId).filter(order -> order.customerId().equals(context.customerId()));
        if (found.isEmpty()) {
            return ToolResults.message("not_found", "No order " + orderId + " was found for this customer.");
        }
        Order order = found.get();
        Span.current().setAttribute("order.status_before", order.status().name());
        return switch (order.status()) {
            case PROCESSING -> {
                orders.save(new Order(order.id(), order.customerId(), OrderStatus.CANCELLED, order.expectedDelivery(),
                        null, order.totalCents()));
                yield ToolResults.message("cancelled", "Order " + orderId + " has been cancelled.");
            }
            case CANCELLED -> ToolResults.message("already_cancelled", "Order " + orderId + " was already cancelled.");
            case SHIPPED, DELIVERED -> ToolResults.of("not_cancellable", Map.of("status", order.status().name(),
                    "message", "Order " + orderId + " has " + order.status().name().toLowerCase()
                            + " and can no longer be cancelled."));
        };
    }

    @Override
    public boolean sideEffects() {
        return true;
    }
}
