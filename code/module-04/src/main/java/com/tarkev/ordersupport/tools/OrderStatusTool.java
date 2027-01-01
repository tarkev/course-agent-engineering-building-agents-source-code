package com.tarkev.ordersupport.tools;

import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.OrderStore;
import java.util.Map;

public final class OrderStatusTool implements Tool {
    public static final ToolSpec SPEC = OrderToolSpecs.GET_ORDER_STATUS;

    private final OrderStore orders;

    public OrderStatusTool(OrderStore orders) {
        this.orders = orders;
    }

    @Override
    public ToolSpec spec() {
        return SPEC;
    }

    @Override
    public ToolResult execute(ToolContext context, Map<String, Object> arguments) {
        String orderId = ToolArguments.orderId(arguments);
        var order = orders.find(orderId);
        if (order.isEmpty() || !order.get().customerId().equals(context.customerId())) {
            String outcome = order.isEmpty() ? "not_found" : "not_authorized";
            // Both outcomes give the model the same text: it must not learn that the order exists.
            return new ToolResult(outcome, ToolResults.message("not_found",
                    "No order " + orderId + " was found for this customer.").content());
        }
        return ToolResults.of("found", ToolResults.order(order.get()));
    }
}
