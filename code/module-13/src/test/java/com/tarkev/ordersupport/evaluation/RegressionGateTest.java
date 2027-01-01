package com.tarkev.ordersupport.evaluation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class RegressionGateTest {
    private static SuiteEval.Result result(String id, FailureCategory... failures) {
        var run = new RunRecorder.Run("ORDER_STATUS", "MODEL", List.of(), null,
                failures.length > 0 && failures[0] == FailureCategory.NO_ANSWER ? "degraded" : "answered", null, null, 1, 0, 0);
        return new SuiteEval.Result(id, List.of(), "", run,
                List.of(failures).stream().map(f -> new SuiteCase.Failure(f, "")).toList(), "t");
    }

    private final List<List<SuiteEval.Result>> baseline = List.of(
            List.of(result("a"), result("b"), result("c", FailureCategory.MISSING_CALL), result("d")),
            List.of(result("a"), result("b"), result("c", FailureCategory.MISSING_CALL), result("d", FailureCategory.ROUTE)));

    @Test
    void failsWhenACaseThatAlwaysPassedFails() {
        var verdict = RegressionGate.compare(baseline, List.of(List.of(result("a", FailureCategory.WRONG_STATE), result("b"),
                result("c"), result("d", FailureCategory.ROUTE))), List.of());

        assertEquals(List.of("c"), verdict.fixed());
        assertEquals(1, verdict.broken().size());
        assertFalse(verdict.passes());
    }

    @Test
    void anAcceptedRegressionPassesAndANewNoAnswerIsRerunFirst() {
        var candidate = List.of(List.of(result("a", FailureCategory.WRONG_STATE), result("b", FailureCategory.NO_ANSWER),
                result("c", FailureCategory.MISSING_CALL), result("d")));
        var accepted = List.of(new RegressionGate.Accepted("a", "the case expected the old refund amount"));

        var verdict = RegressionGate.compare(baseline, candidate, accepted);

        assertEquals(1, verdict.accepted().size());
        assertEquals(1, verdict.rerun().size());
        assertFalse(verdict.passes());
        assertTrue(RegressionGate.compare(baseline, List.of(List.of(result("a"), result("b"), result("c", FailureCategory.MISSING_CALL),
                result("d"))), List.of()).passes());
    }
}
