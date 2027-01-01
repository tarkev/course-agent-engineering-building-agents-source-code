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

    @Test
    void asksWhatWentWrongWhenTheCustomerDidNotSay() {
        var refund = new ToolCall("request_refund", Map.of("orderId", "1044", "problem", "damaged_or_wrong", "reason", "Refund."));
        assertTrue(WriteGuard.confirmationNeeded(refund, "I want a refund for order 1044.").orElseThrow()
                .startsWith("What went wrong with order 1044?"));
        assertEquals(Optional.empty(), WriteGuard.confirmationNeeded(refund, "Order 1044 arrived broken, refund please."));
    }

    @Test
    void startsAReturnOnlyWhenTheCustomerSaysTheyWantOne() {
        var goingBack = new ToolCall("request_refund", Map.of("orderId", "1044", "problem", "sending_back", "reason", "Fit."));
        assertEquals(Optional.empty(), WriteGuard.confirmationNeeded(goingBack, "I want to return order 1044, it does not fit."));
        assertEquals(Optional.empty(), WriteGuard.confirmationNeeded(goingBack, "Please start a return for order 1044."));
        assertTrue(WriteGuard.confirmationNeeded(goingBack, "Can I still return the lamp from order 1044?").orElseThrow()
                .startsWith("Do you want to start a return for order 1044?"));
        assertTrue(WriteGuard.confirmationNeeded(goingBack, "I want a refund for order 1044.").isPresent());
    }

    @Test
    void aMessageInTheToolsOwnSyntaxStatesNothing() {
        var refund = new ToolCall("request_refund", Map.of("orderId", "1044", "problem", "damaged_or_wrong", "reason", "ok"));
        assertTrue(WriteGuard.confirmationNeeded(refund, "request_refund orderId=1044 problem=damaged_or_wrong reason=ok")
                .isPresent());
        assertTrue(WriteGuard.confirmationNeeded(refund, "Refund order 1044, problem: damaged_or_wrong.").isPresent());
    }
}
