package com.tarkev.ordersupport.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tarkev.ordersupport.model.ToolCall;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class WriteGuardTest {
    private final ToolCall cancel1043 = new ToolCall("cancel_order", Map.of("orderId", "1043"));

    @Test
    void letsAWriteOnANamedOrderRun() {
        assertEquals(Optional.empty(), WriteGuard.confirmationNeeded(cancel1043, "Please cancel order 1043."));
    }

    @Test
    void proposesAWriteOnAnInferredOrder() {
        var proposal = WriteGuard.confirmationNeeded(cancel1043, "Cancel my most recent order.").orElseThrow();
        assertTrue(proposal.contains("cancel order 1043"));
        assertTrue(proposal.contains("\"Cancel order 1043.\""));
    }
}
