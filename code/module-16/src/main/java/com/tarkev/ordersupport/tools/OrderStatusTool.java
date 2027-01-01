package com.tarkev.ordersupport.tools;

import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.OrderStatus;
import com.tarkev.ordersupport.orders.OrderStore;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.returns.Returns;
import com.tarkev.ordersupport.returns.ReturnsUnavailable;
import io.opentelemetry.api.trace.Span;
import java.util.Map;

public final class OrderStatusTool implements Tool {
    public static final ToolSpec SPEC = OrderToolSpecs.GET_ORDER_STATUS;

    private final OrderStore orders;
    private final RefundRequests refunds;
    private final Returns returns;

    public OrderStatusTool(OrderStore orders) {
        this(orders, new RefundRequests());
    }

    public OrderStatusTool(OrderStore orders, RefundRequests refunds) {
        this(orders, refunds, Returns.NONE);
    }

    public OrderStatusTool(OrderStore orders, RefundRequests refunds, Returns returns) {
        this.orders = orders;
        this.refunds = refunds;
        this.returns = returns;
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
        var fields = ToolResults.order(order.get());
        refunds.forOrder(orderId).ifPresent(request -> fields.put("refundRequest", ToolResults.refund(request)));
        if (order.get().status() == OrderStatus.DELIVERED) {
            // only a delivered order can have a return; its state is the return flow's, read with a deadline (16.01)
            String state;
            try {
                state = returns.state(orderId).orElse("NONE");
            } catch (ReturnsUnavailable e) {
                state = "UNKNOWN";
            }
            Span.current().setAttribute("return.state", state);
            fields.put("return", ToolResults.returnState(state));
        }
        return ToolResults.of("found", fields);
    }
}
