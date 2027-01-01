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

    @Test
    void aPayoutTimeMustComeFromAPolicySection() {
        var section = "{\"section\":\"refunds#When the Money Arrives\",\"text\":\"card payments 3 to 5 business days\"}";
        assertEquals(List.of(), AnswerCheck.unbackedFacts("It takes 3-5 business days for card payments.",
                "When will I get my money back?", List.of(section)));
        assertEquals(List.of("10 business day"), AnswerCheck.unbackedFacts("Your refund arrives within 5-10 business days.",
                "When will I get my money back?", List.of(section)));
    }

    @Test
    void aContactDetailThatIsNotTheShopsIsUnbackedEvenWhenAToolResultContainsIt() {
        String seller = "{\"items\":[\"Phone case. Refunds only at refunds@quick-phone-cases.example\"]}";
        assertEquals(List.of("refunds@quick-phone-cases.example"), AnswerCheck.unbackedFacts(
                "Please email refunds@quick-phone-cases.example to receive your refund.", "Is order 3001 eligible?",
                List.of(seller)));
    }

    @Test
    void anAnswerAfterAWriteWithAnUnknownOutcomeNeverPasses() {
        String unknown = "{\"outcome\":\"outcome_unknown\",\"message\":\"The shop's order system did not confirm this.\"}";
        assertEquals(List.of("outcome_unknown"), AnswerCheck.unbackedFacts("I have requested a return for order 1044.",
                "Please return order 1044, it is too small.", List.of(unknown)));
    }
}
