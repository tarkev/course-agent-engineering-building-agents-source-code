package com.tarkev.ordersupport.agent;

import com.tarkev.ordersupport.classification.SupportCategory;
import java.time.Duration;
import java.util.Map;

/**
 * A budget per request type (6.05), from RouteProfile: one step more than the most measured (three model calls, one
 * of them routing), about twice the most prompt tokens, and never less time than a cold model load (about 7 s) plus a step.
 */
public final class RequestBudgets {
    public static final Duration LONGEST = Duration.ofSeconds(12);

    private static final Map<SupportCategory, ExecutionBudget> BY_CATEGORY = Map.of(
            SupportCategory.ORDER_STATUS, new ExecutionBudget(3, 4, 0, 2_500, Duration.ofSeconds(10)),
            SupportCategory.CANCELLATION, new ExecutionBudget(3, 4, 1, 3_000, LONGEST),
            SupportCategory.REFUND, new ExecutionBudget(3, 4, 1, 3_600, LONGEST),
            SupportCategory.DELIVERY_PROBLEM, new ExecutionBudget(3, 4, 1, 3_600, LONGEST),
            SupportCategory.OTHER, new ExecutionBudget(1, 0, 0, 1_000, Duration.ofSeconds(8)));

    private RequestBudgets() {
    }

    public static ExecutionBudget forCategory(SupportCategory category) {
        return BY_CATEGORY.getOrDefault(category, ExecutionBudget.DEFAULT);
    }
}
