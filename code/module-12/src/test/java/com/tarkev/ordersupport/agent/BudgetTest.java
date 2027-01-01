package com.tarkev.ordersupport.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.tarkev.ordersupport.model.ToolCall;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class BudgetTest {
    private final ToolCall status1042 = new ToolCall("get_order_status", Map.of("orderId", "1042"));

    @Test
    void stopsAfterTheLastStep() {
        var budget = new Budget(new ExecutionBudget(2, 10, 1, 10_000, Duration.ofMinutes(1)));
        budget.stepTaken(100);
        assertEquals(Optional.empty(), budget.beforeStep());
        budget.stepTaken(100);
        assertEquals(Optional.of("steps"), budget.beforeStep());
    }

    @Test
    void stopsWhenPromptsAddUpToTheTokenLimit() {
        var budget = new Budget(new ExecutionBudget(10, 10, 1, 1_000, Duration.ofMinutes(1)));
        budget.stepTaken(600);
        budget.stepTaken(600);
        assertEquals(Optional.of("prompt_tokens"), budget.beforeStep());
    }

    @Test
    void refusesARepeatedCallAndASecondWrite() {
        var budget = new Budget(ExecutionBudget.DEFAULT);
        assertEquals(Optional.empty(), budget.admit(status1042, false));
        assertEquals(Optional.of("repeated_call"), budget.admit(status1042, false));
        assertEquals(Optional.empty(), budget.admit(new ToolCall("cancel_order", Map.of("orderId", "1043")), true));
        assertEquals(Optional.of("writes"), budget.admit(new ToolCall("cancel_order", Map.of("orderId", "1046")), true));
    }
}
