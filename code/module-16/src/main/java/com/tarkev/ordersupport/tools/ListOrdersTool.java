package com.tarkev.ordersupport.tools;

import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.Order;
import com.tarkev.ordersupport.orders.OrderStatus;
import com.tarkev.ordersupport.orders.OrderStore;
import com.tarkev.ordersupport.refunds.RefundRequests;
import io.opentelemetry.api.trace.Span;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public final class ListOrdersTool implements Tool {
    static final int LIMIT = 10;

    private final OrderStore orders;
    private final RefundRequests refunds;

    public ListOrdersTool(OrderStore orders) {
        this(orders, new RefundRequests());
    }

    public ListOrdersTool(OrderStore orders, RefundRequests refunds) {
        this.orders = orders;
        this.refunds = refunds;
    }

    @Override
    public ToolSpec spec() {
        return OrderToolSpecs.LIST_ORDERS;
    }

    @Override
    public ToolResult execute(ToolContext context, Map<String, Object> arguments) {
        var all = orders.ordersOf(context.customerId());
        var shown = all.stream().limit(LIMIT).toList();
        Span.current().setAttribute("tool.results_returned", shown.size());
        Span.current().setAttribute("tool.results_truncated", all.size() > shown.size());
        if (shown.isEmpty()) {
            return ToolResults.message("none", "This customer has no orders.");
        }
        String arrivesNext = all.stream()
                .filter(order -> order.status() == OrderStatus.PROCESSING || order.status() == OrderStatus.SHIPPED)
                .min(Comparator.comparing(Order::expectedDelivery)).map(Order::id).orElse("");
        var items = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < shown.size(); i++) {
            var fields = ToolResults.order(shown.get(i));
            fields.put("newest", i == 0);
            fields.put("arrivesNext", shown.get(i).id().equals(arrivesNext));
            fields.put("items", orders.items(shown.get(i).id()));
            refunds.forOrder(shown.get(i).id()).ifPresent(request -> fields.put("refundRequest", ToolResults.refund(request)));
            items.add(fields);
        }
        return ToolResults.of("found", Map.of("orders", items, "orderedBy", "newest first",
                "notShown", all.size() - shown.size()));
    }
}
