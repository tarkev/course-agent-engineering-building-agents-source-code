package com.tarkev.ordersupport.operations;

import com.tarkev.ordersupport.agent.RequestBudgets;
import com.tarkev.ordersupport.classification.SupportCategory;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.tools.Tool;
import com.tarkev.ordersupport.tools.ToolPolicy;
import java.time.Clock;
import java.util.stream.Collectors;

/**
 * What each request can do, read from the code that decides it (14.04): the tools a route offers by the source of its
 * route, which of them write, and how many writes one request may make. An inventory from memory is the one that
 * misses the capability that matters.
 */
public final class CapabilityReport {
    public static void main(String[] args) {
        var policy = new ToolPolicy(new InMemoryOrders(), new RefundRequests(), Clock.systemDefaultZone());
        System.out.printf("%-17s %-6s %-6s %s%n", "route", "source", "writes", "tools (* changes a record)");
        for (SupportCategory category : SupportCategory.values()) {
            for (var source : SupportRequestRouter.Source.values()) {
                if (source == SupportRequestRouter.Source.PERSON) {
                    continue;   // a person's route runs no tools
                }
                var tools = policy.toolsFor(new SupportRequestRouter.Route(category, null, source));
                int writes = tools.stream().anyMatch(Tool::sideEffects) ? RequestBudgets.forCategory(category).maxWrites() : 0;
                System.out.printf("%-17s %-6s %6d %s%n", category, source, writes, tools.stream()
                        .map(tool -> tool.spec().name() + (tool.sideEffects() ? "*" : "")).collect(Collectors.joining(", ")));
            }
        }
    }
}
