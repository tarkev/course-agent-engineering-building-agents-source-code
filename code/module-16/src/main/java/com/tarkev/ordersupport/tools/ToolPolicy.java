package com.tarkev.ordersupport.tools;

import com.tarkev.ordersupport.classification.SupportCategory;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.OrderStore;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.retrieval.PolicyIndex;
import com.tarkev.ordersupport.returns.Returns;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ToolPolicy {
    private final Map<SupportCategory, List<Tool>> byCategory;
    private static final Set<String> READ_ONLY = Set.of("get_order_status", "list_orders", "search_policy");

    public ToolPolicy(OrderStore orders, RefundRequests refunds, Clock clock) {
        this(orders, refunds, clock, Returns.NONE);
    }

    public ToolPolicy(OrderStore orders, RefundRequests refunds, Clock clock, Returns returns) {
        this(orders, refunds, clock, returns, null);
    }

    /** With a policy index, every route also gets search_policy: questions about rules come with every request type. */
    public ToolPolicy(OrderStore orders, RefundRequests refunds, Clock clock, Returns returns, PolicyIndex policies) {
        Tool status = new OrderStatusTool(orders, refunds, returns);
        Tool list = new ListOrdersTool(orders, refunds);
        Tool cancel = new CancelOrderTool(orders);
        Tool refund = new RequestRefundTool(orders, refunds, clock, returns);
        List<Tool> rules = policies == null ? List.of() : List.of(new SearchPolicyTool(policies));
        byCategory = Map.of(
                SupportCategory.ORDER_STATUS, concat(List.of(status, list), rules),
                SupportCategory.CANCELLATION, concat(List.of(status, list, cancel), rules),
                SupportCategory.REFUND, concat(List.of(status, list, refund), rules),
                SupportCategory.DELIVERY_PROBLEM, concat(List.of(status, list, refund), rules),
                SupportCategory.OTHER, rules);
    }

    public List<Tool> toolsFor(SupportCategory category) {
        return byCategory.get(category);
    }

    public List<Tool> toolsFor(SupportRequestRouter.Route route) {
        var tools = byCategory.get(route.category());
        return route.source() == SupportRequestRouter.Source.MODEL ? tools
                : tools.stream().filter(tool -> READ_ONLY.contains(tool.spec().name())).toList();
    }

    private static List<Tool> concat(List<Tool> tools, List<Tool> more) {
        return java.util.stream.Stream.concat(tools.stream(), more.stream()).toList();
    }
}
