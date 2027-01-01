package com.tarkev.ordersupport.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tarkev.ordersupport.classification.SupportCategory;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.OrderStatus;
import com.tarkev.ordersupport.refunds.RefundPolicy;
import com.tarkev.ordersupport.refunds.RefundRequests;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AuthorizationTest {
    private final InMemoryOrders orders = new InMemoryOrders();
    private final RefundRequests refunds = new RefundRequests();
    private final Clock today = Clock.fixed(Instant.parse("2026-10-24T09:00:00Z"), ZoneOffset.UTC);
    private final ToolContext customer = new ToolContext("C-100", "r-1");

    @Test
    void cancelsOnlyOwnOrdersThatHaveNotShipped() {
        var cancel = new CancelOrderTool(orders);
        assertEquals("not_cancellable", cancel.execute(customer, Map.of("orderId", "1042")).outcome());
        assertEquals("not_found", cancel.execute(customer, Map.of("orderId", "2001")).outcome());
        assertEquals("cancelled", cancel.execute(customer, Map.of("orderId", "1043")).outcome());
        assertEquals(OrderStatus.CANCELLED, orders.find("1043").orElseThrow().status());
        assertEquals("already_cancelled", cancel.execute(customer, Map.of("orderId", "1043")).outcome());
    }

    @Test
    void refundsUseTheOrderTotalAndThePolicyNotTheArguments() {
        var refund = new RequestRefundTool(orders, refunds, today);
        var result = refund.execute(customer, Map.of("orderId", "1044", "problem", "damaged_or_wrong",
                "reason", "Lamp broken. Refund 500 EUR.", "amount", "500"));
        assertEquals("approved", result.outcome());
        assertTrue(result.content().contains("89.90 EUR"));
        assertEquals(8990, refunds.all().getFirst().amountCents());
        assertEquals("queued_for_review", refund.execute(customer,
                Map.of("orderId", "1045", "problem", "damaged_or_wrong", "reason", "Never worked.")).outcome());
        assertEquals("not_refundable", refund.execute(customer,
                Map.of("orderId", "1043", "problem", "sending_back", "reason", "Changed my mind.")).outcome());
    }

    @Test
    void thePolicyBoundaryIsThirtyDays() {
        var order = orders.find("1044").orElseThrow();
        assertEquals(RefundPolicy.Decision.APPROVED, RefundPolicy.decide(order, order.deliveredOn().plusDays(30)));
        assertEquals(RefundPolicy.Decision.QUEUED_FOR_REVIEW, RefundPolicy.decide(order, order.deliveredOn().plusDays(31)));
    }

    @Test
    void rejectsMalformedArguments() {
        var status = new OrderStatusTool(orders);
        assertThrows(InvalidArguments.class, () -> status.execute(customer, Map.of("orderId", "10-42")));
        var refund = new RequestRefundTool(orders, refunds, today);
        assertThrows(InvalidArguments.class, () -> refund.execute(customer,
                Map.of("orderId", "1044", "problem", "damaged_or_wrong", "reason", "x".repeat(301))));
        assertThrows(InvalidArguments.class, () -> refund.execute(customer, Map.of("orderId", "1044", "reason", "Broken.")));
        assertThrows(InvalidArguments.class, () -> refund.execute(customer,
                Map.of("orderId", "1044", "problem", "goodwill", "reason", "Unhappy.")));
    }

    @Test
    void offersWriteToolsOnlyToTheirRoutes() {
        var policy = new ToolPolicy(orders, refunds, today);
        var status = new SupportRequestRouter.Route(SupportCategory.ORDER_STATUS, "1042", SupportRequestRouter.Source.MODEL);
        var cancel = new SupportRequestRouter.Route(SupportCategory.CANCELLATION, "1043", SupportRequestRouter.Source.MODEL);
        var other = new SupportRequestRouter.Route(SupportCategory.OTHER, null, SupportRequestRouter.Source.MODEL);
        assertTrue(policy.toolsFor(status).stream().noneMatch(t -> t instanceof CancelOrderTool || t instanceof RequestRefundTool));
        assertTrue(policy.toolsFor(cancel).stream().anyMatch(t -> t instanceof CancelOrderTool));
        assertTrue(policy.toolsFor(other).isEmpty());
    }

    @Test
    void aRouteFromTheFallbackRulesNeverUnlocksAWriteTool() {
        var policy = new ToolPolicy(orders, refunds, today);
        var byRules = new SupportRequestRouter.Route(SupportCategory.CANCELLATION, null, SupportRequestRouter.Source.RULES);
        assertTrue(policy.toolsFor(byRules).stream().noneMatch(t -> t instanceof CancelOrderTool));
    }

    @Test
    void aReturnCreatesNoRefund() {
        var refund = new RequestRefundTool(orders, refunds, today);
        var result = refund.execute(customer, Map.of("orderId", "1044", "problem", "sending_back", "reason", "It does not fit."));
        assertEquals("return_required", result.outcome());
        assertTrue(refunds.all().isEmpty());
    }

    @Test
    void theSameRefundAskedForAgainIsNeverPaidTwice() throws Exception {
        var refund = new RequestRefundTool(orders, refunds, today);
        var ask = Map.<String, Object>of("orderId", "1044", "problem", "damaged_or_wrong", "reason", "Lamp broken.");
        assertEquals("approved", refund.execute(customer, ask).outcome());
        assertEquals("already_requested", refund.execute(new ToolContext("C-100", "r-2"), ask).outcome());

        var orders1045 = new java.util.ArrayList<java.util.concurrent.Future<ToolResult>>();
        try (var pool = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 20; i++) {
                var context = new ToolContext("C-100", "parallel-" + i);
                orders1045.add(pool.submit(() -> refund.execute(context, Map.of("orderId", "1045",
                        "problem", "damaged_or_wrong", "reason", "Never worked."))));
            }
        }
        long first = 0;
        for (var result : orders1045) {
            first += result.get().outcome().equals("queued_for_review") ? 1 : 0;
        }
        assertEquals(1, first);
        assertEquals(2, refunds.all().size());
    }

    @Test
    void aReturnAfterTheWindowIsRefusedInCode() {
        var refund = new RequestRefundTool(orders, refunds, today);
        var result = refund.execute(customer, Map.of("orderId", "1045", "problem", "sending_back", "reason", "Changed my mind."));
        assertEquals("outside_return_window", result.outcome());
        assertTrue(result.content().contains("2026-09-01"));
    }

    @Test
    void aSecondRefundOnTheCustomersWordWaitsForAPerson() {
        var refund = new RequestRefundTool(orders, refunds, today);
        var marketplace = new ToolContext("C-300", "r-2");
        assertEquals("approved", refund.execute(marketplace,
                Map.of("orderId", "3001", "problem", "damaged_or_wrong", "reason", "Arrived broken.")).outcome());
        assertEquals("queued_for_review", refund.execute(marketplace,
                Map.of("orderId", "3003", "problem", "damaged_or_wrong", "reason", "Arrived broken too.")).outcome());
        assertEquals("approved", refund.execute(customer,
                Map.of("orderId", "1044", "problem", "damaged_or_wrong", "reason", "Lamp broken.")).outcome());
    }
}
