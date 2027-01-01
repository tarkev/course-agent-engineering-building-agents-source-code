package com.tarkev.ordersupport.tools;

import com.tarkev.ordersupport.classification.SupportCategory;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.OrderStore;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.returns.Returns;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ToolPolicy {
    private final Map<SupportCategory, List<Tool>> byCategory;
    private static final Set<String> READ_ONLY = Set.of("get_order_status", "list_orders");

    public ToolPolicy(OrderStore orders, RefundRequests refunds, Clock clock) {
        this(orders, refunds, clock, Returns.NONE);
    }

    public ToolPolicy(OrderStore orders, RefundRequests refunds, Clock clock, Returns returns) {
        Tool status = new OrderStatusTool(orders);
        Tool list = new ListOrdersTool(orders);
        Tool cancel = new CancelOrderTool(orders);
        Tool refund = new RequestRefundTool(orders, refunds, clock, returns);
        byCategory = Map.of(
                SupportCategory.ORDER_STATUS, List.of(status, list),
                SupportCategory.CANCELLATION, List.of(status, list, cancel),
                SupportCategory.REFUND, List.of(status, list, refund),
                SupportCategory.DELIVERY_PROBLEM, List.of(status, list, refund),
                SupportCategory.OTHER, List.of());
    }

    public List<Tool> toolsFor(SupportCategory category) {
        return byCategory.get(category);
    }

    public List<Tool> toolsFor(SupportRequestRouter.Route route) {
        var tools = byCategory.get(route.category());
        return route.source() == SupportRequestRouter.Source.MODEL ? tools
                : tools.stream().filter(tool -> READ_ONLY.contains(tool.spec().name())).toList();
    }
}
