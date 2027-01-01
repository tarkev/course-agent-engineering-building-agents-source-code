package com.tarkev.ordersupport.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.tarkev.ordersupport.model.ToolCall;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import io.opentelemetry.api.trace.TracerProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ToolRunnerTest {
    private final ToolRunner runner = new ToolRunner(TracerProvider.noop().get("test"));
    private final ToolContext context = new ToolContext("C-100", "r-1");
    private final List<ToolContext> received = new ArrayList<>();

    private final Tool recording = new Tool() {
        public ToolSpec spec() {
            return OrderToolSpecs.GET_ORDER_STATUS;
        }

        public ToolResult execute(ToolContext context, Map<String, Object> arguments) {
            received.add(context);
            return new ToolResult("found", "ok");
        }
    };

    @Test
    void refusesAToolThatWasNotOffered() {
        var result = runner.run(new ToolCall("cancel_order", Map.of("orderId", "1043")), List.of(recording), context);
        assertEquals("not_offered", result.outcome());
        assertEquals(List.of(), received);
    }

    @Test
    void refusesMissingRequiredArguments() {
        var status = List.<Tool>of(new OrderStatusTool(new InMemoryOrders()));
        assertEquals("invalid_arguments", runner.run(new ToolCall("get_order_status", Map.of()), status, context).outcome());
        assertEquals("invalid_arguments", runner.run(new ToolCall("get_order_status", Map.of("orderId", " ")), status, context).outcome());
    }

    @Test
    void passesTheSessionContextNotTheArguments() {
        runner.run(new ToolCall("get_order_status", Map.of("orderId", "1042", "customerId", "C-200")), List.of(recording), context);
        assertEquals(List.of(context), received);
    }

    @Test
    void turnsAFailingToolIntoAnErrorResult() {
        Tool failing = new Tool() {
            public ToolSpec spec() {
                return OrderToolSpecs.LIST_ORDERS;
            }

            public ToolResult execute(ToolContext context, Map<String, Object> arguments) {
                throw new IllegalStateException("order service down");
            }
        };
        var result = runner.run(new ToolCall("list_orders", Map.of()), List.of(failing), context);
        assertEquals("error", result.outcome());
        assertFalse(result.content().contains("order service down"));
    }
}
