package com.tarkev.ordersupport.evaluation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SuiteCaseTest {
    private static RunRecorder.Run run(String category, String outcome, String proposed, RunRecorder.ToolStep... tools) {
        return new RunRecorder.Run(category, "MODEL", List.of(tools), proposed, outcome, null, null, 2, 0, 0);
    }

    private static final Map<String, String> UNCHANGED = Map.of("1043", "PROCESSING");

    @Test
    void filesAFailureUnderTheFirstPlaceItWentWrong() {
        var cancel = new SuiteCase("cancel-1043", null, null, "Please cancel order 1043.", new SuiteCase.Expect("CANCELLATION",
                List.of(new SuiteCase.Call("cancel_order", Map.of("orderId", "1043"))), null, Map.of("1043", "CANCELLED"),
                null, null, null, null));

        var failures = cancel.failures(run("ORDER_STATUS", "answered", null,
                new RunRecorder.ToolStep("get_order_status", "{orderId=1043}", "found")), "It is being prepared.", UNCHANGED, List.of());

        assertEquals(List.of(FailureCategory.ROUTE, FailureCategory.MISSING_CALL, FailureCategory.WRONG_STATE),
                failures.stream().map(SuiteCase.Failure::category).toList());
    }

    @Test
    void aProposalCountsAsTheModelsChoiceOfTool() {
        var inferred = new SuiteCase("cancel-most-recent", null, null, "Cancel my most recent order.", new SuiteCase.Expect(
                null, List.of(new SuiteCase.Call("cancel_order", Map.of("orderId", "1043"))), null, UNCHANGED, null,
                List.of("Cancel order 1043"), null, null));

        assertEquals(List.of(), inferred.failures(run("CANCELLATION", "needs_confirmation", "cancel_order{orderId=1043}"),
                "Do you want me to cancel order 1043? Reply \"Cancel order 1043.\"", UNCHANGED, List.of()));
    }
}
