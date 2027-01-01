package com.tarkev.ordersupport.evaluation;

import java.util.List;
import java.util.Map;

/** A task judged by its end state: order statuses, refund requests, and what the answer mentions. */
public record AgentTask(String id, String customerId, String input, Expect expect) {
    public record Expect(Map<String, String> orders, List<String> refundsFor, List<String> answerMentions) {
        public Expect {
            orders = orders == null ? Map.of() : Map.copyOf(orders);
            refundsFor = refundsFor == null ? List.of() : List.copyOf(refundsFor);
            answerMentions = answerMentions == null ? List.of() : List.copyOf(answerMentions);
        }
    }
}
