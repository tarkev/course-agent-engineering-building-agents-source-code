package com.tarkev.ordersupport.tools;

import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.OrderStore;
import io.opentelemetry.api.trace.Span;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public final class ListOrdersTool implements Tool {
    static final int LIMIT = 10;

    private final OrderStore orders;

    public ListOrdersTool(OrderStore orders) {
        this.orders = orders;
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
        var items = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < shown.size(); i++) {
            var fields = ToolResults.order(shown.get(i));
            fields.put("newest", i == 0);
            items.add(fields);
        }
        return ToolResults.of("found", Map.of("orders", items, "orderedBy", "newest first",
                "notShown", all.size() - shown.size()));
    }
}
