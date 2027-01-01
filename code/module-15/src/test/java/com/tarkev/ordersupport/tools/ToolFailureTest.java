package com.tarkev.ordersupport.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.tarkev.ordersupport.model.ToolCall;
import com.tarkev.ordersupport.orders.DelayedOrderStore;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.OrderStatus;
import com.tarkev.ordersupport.refunds.RefundRequests;
import io.opentelemetry.api.trace.TracerProvider;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ToolFailureTest {
    private final ToolRunner runner = new ToolRunner(TracerProvider.noop().get("test"));
    private final ToolContext context = new ToolContext("C-100", "r-1");
    private final Clock today = Clock.fixed(Instant.parse("2026-10-24T09:00:00Z"), ZoneOffset.UTC);

    @Test
    void retriesAReadOnceAfterATransientFailure() {
        var calls = new AtomicInteger();
        Tool flaky = new Tool() {
            public ToolSpec spec() {
                return OrderToolSpecs.LIST_ORDERS;
            }

            public ToolResult execute(ToolContext context, Map<String, Object> arguments) {
                if (calls.incrementAndGet() == 1) {
                    throw new TransientToolFailure("connection reset");
                }
                return ToolResults.message("found", "ok");
            }
        };
        assertEquals("found", runner.run(new ToolCall("list_orders", Map.of()), List.of(flaky), context).outcome());
        assertEquals(2, calls.get());
    }

    @Test
    void theSameRefundCallTwiceInOneRequestCreatesOneRefund() {
        var refunds = new RefundRequests();
        var refund = List.<Tool>of(new RequestRefundTool(new InMemoryOrders(), refunds, today));
        var call = new ToolCall("request_refund", Map.of("orderId", "1044", "problem", "damaged_or_wrong", "reason", "Lamp broken."));
        assertEquals("approved", runner.run(call, refund, context).outcome());
        assertEquals("approved", runner.run(call, refund, context).outcome());
        assertEquals(1, refunds.all().size());
    }

    @Test
    void aWriteThatTimesOutIsUnknownNotRetriedAndMayStillHappen() throws Exception {
        var orders = new InMemoryOrders();
        var slow = List.<Tool>of(new CancelOrderTool(new DelayedOrderStore(orders, Duration.ofMillis(1500))));
        var result = runner.run(new ToolCall("cancel_order", Map.of("orderId", "1043")), slow, context);
        assertEquals("outcome_unknown", result.outcome());
        Thread.sleep(2500);
        assertEquals(OrderStatus.CANCELLED, orders.find("1043").orElseThrow().status());
        var repeat = runner.run(new ToolCall("cancel_order", Map.of("orderId", "1043")), slow, context);
        assertEquals("in_progress", repeat.outcome());
    }
}
