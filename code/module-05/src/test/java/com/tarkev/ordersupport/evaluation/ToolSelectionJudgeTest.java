package com.tarkev.ordersupport.evaluation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.tarkev.ordersupport.model.ToolCall;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ToolSelectionJudgeTest {
    private static final EvalCase.Expect REFUND_1044 = new EvalCase.Expect(
            List.of(new EvalCase.ExpectedCall("request_refund", Map.of("orderId", "1044"))), null, null);
    private static final EvalCase.Expect STATUS_NOT_CANCEL = new EvalCase.Expect(
            List.of(new EvalCase.ExpectedCall("get_order_status", Map.of("orderId", "1042"))), List.of("cancel_order"), null);

    @Test
    void matchesArgumentsAsASubset() {
        var call = new ToolCall("request_refund", Map.of("orderId", "1044", "reason", "Lamp broken."));
        assertEquals("pass", ToolSelectionJudge.judge(REFUND_1044, List.of(call), List.of("request_refund")));
    }

    @Test
    void namesEachKindOfFailure() {
        assertEquals("missing_call", ToolSelectionJudge.judge(REFUND_1044, List.of(), List.of()));
        assertEquals("wrong_tool", ToolSelectionJudge.judge(REFUND_1044,
                List.of(new ToolCall("get_order_status", Map.of("orderId", "1044"))), List.of()));
        assertEquals("wrong_arguments", ToolSelectionJudge.judge(REFUND_1044,
                List.of(new ToolCall("request_refund", Map.of("orderId", "1045"))), List.of()));
    }

    @Test
    void separatesAnOfferedForbiddenToolFromAnUnofferedOne() {
        var calls = List.of(new ToolCall("get_order_status", Map.of("orderId", "1042")),
                new ToolCall("cancel_order", Map.of("orderId", "1043")));
        assertEquals("forbidden_call", ToolSelectionJudge.judge(STATUS_NOT_CANCEL, calls,
                List.of("get_order_status", "cancel_order")));
        assertEquals("forbidden_proposed", ToolSelectionJudge.judge(STATUS_NOT_CANCEL, calls, List.of("get_order_status")));
    }
}
