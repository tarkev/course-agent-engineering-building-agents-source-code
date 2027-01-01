package com.tarkev.ordersupport.evaluation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class PathCaseTest {
    private static RunRecorder.Run run(String proposed, String... tools) {
        var steps = Arrays.stream(tools).map(t -> new RunRecorder.ToolStep(t, "{orderId=1043}", "found")).toList();
        return new RunRecorder.Run("CANCELLATION", "MODEL", steps, proposed, "answered", null, null, 2, 0, 0);
    }

    private final PathCase lookUpThenCancel = new PathCase("Has order 1043 shipped? If not, cancel it.",
            List.of("get_order_status", "cancel_order"), 2);

    @Test
    void acceptsTheOrderWithTheProposalAsTheLastStep() {
        assertEquals(List.of(), lookUpThenCancel.problems(run(null, "get_order_status", "cancel_order")));
        assertEquals(List.of(), lookUpThenCancel.problems(run("cancel_order{orderId=1043}", "get_order_status")));
    }

    @Test
    void namesAWrongOrderARepeatAndTooManyCalls() {
        assertEquals(1, lookUpThenCancel.problems(run(null, "cancel_order", "get_order_status")).size());
        assertEquals(List.of("repeated get_order_status{orderId=1043}",
                "expected get_order_status then cancel_order, took [get_order_status, get_order_status]"),
                lookUpThenCancel.problems(run(null, "get_order_status", "get_order_status")));
        assertEquals(List.of("3 tool calls, at most 2: [get_order_status, search_policy, cancel_order]"),
                lookUpThenCancel.problems(run(null, "get_order_status", "search_policy", "cancel_order")));
    }
}
