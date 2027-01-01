package com.tarkev.ordersupport.tools;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.returns.Returns;
import com.tarkev.ordersupport.returns.ReturnsUnavailable;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ReturnStateTest {
    private final ToolContext customer = new ToolContext("C-100", "r-1");

    private String lookUp(Returns returns, String orderId) {
        return new OrderStatusTool(new InMemoryOrders(), new RefundRequests(), returns)
                .execute(customer, Map.of("orderId", orderId)).content();
    }

    @Test
    void aReturnFlowThatDoesNotAnswerIsUnknownNotNone() {
        Returns silent = new Returns() {
            @Override
            public Optional<String> start(String orderId, String customerId) {
                return Optional.empty();
            }

            @Override
            public Optional<String> state(String orderId) {
                throw new ReturnsUnavailable("no answer", null);
            }
        };
        assertTrue(lookUp(silent, "1044").contains("\"state\":\"unknown\""));
        assertTrue(lookUp(Returns.fixed(Map.of()), "1044").contains("\"state\":\"none\""));
        assertTrue(lookUp(Returns.fixed(Map.of("1044", "LABEL_SENT")), "1044").contains("The return label was sent"));
        assertFalse(lookUp(silent, "1042").contains("\"return\""));   // shipped, not delivered: no return possible
    }
}
