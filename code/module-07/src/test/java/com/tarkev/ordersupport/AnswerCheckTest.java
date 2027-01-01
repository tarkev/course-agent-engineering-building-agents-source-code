package com.tarkev.ordersupport;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class AnswerCheckTest {
    private static final String TOOL_RESULT = "Order 1043: status PROCESSING, expected delivery 2026-11-03.";

    @Test
    void acceptsFactsFromTheToolResultAndTheQuestion() {
        assertEquals(List.of(), AnswerCheck.unbackedFacts("Order 1043 arrives on 2026-11-03, 10 days after 2026-10-24.",
                "Today is 2026-10-24. When does order 1043 arrive?", List.of(TOOL_RESULT)));
    }

    @Test
    void reportsADateNoSourceContains() {
        assertEquals(List.of("2026-10-30"), AnswerCheck.unbackedFacts("Order 1043 arrives on 2026-10-30.",
                "When does order 1043 arrive?", List.of(TOOL_RESULT)));
    }

    @Test
    void reportsEverythingWhenNoToolWasCalled() {
        assertEquals(List.of("1042", "2026-10-27"), AnswerCheck.unbackedFacts("Order 1042 arrives on 2026-10-27.",
                "And when will it arrive?", List.of()));
    }
}
