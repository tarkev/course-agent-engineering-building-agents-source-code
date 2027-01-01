package com.tarkev.ordersupport.evaluation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DecisionScoresTest {
    @Test
    void scoresArgumentsOnlyWhereTheToolWasChosen() {
        var cancel = new SuiteCase("cancel-1043", null, null, "Please cancel order 1043.", new SuiteCase.Expect(null,
                List.of(new SuiteCase.Call("cancel_order", Map.of("orderId", "1043"))), null, null, null, null, null, null));
        var missed = new RunRecorder.Run("CANCELLATION", "MODEL", List.of(), null, "answered", null, null, 1, 0, 0);
        var result = new SuiteEval.Result("cancel-1043", List.of(), "", missed,
                List.of(new SuiteCase.Failure(FailureCategory.MISSING_CALL, "cancel_order")), "t");

        var scores = DecisionScores.score(List.of(cancel), List.of(result));

        assertEquals(new DecisionScores.Score("tool choice", 0, 1, List.of("cancel-1043")), scores.get(3));
        assertEquals(new DecisionScores.Score("tool arguments", 0, 0, List.of()), scores.get(4));
    }
}
