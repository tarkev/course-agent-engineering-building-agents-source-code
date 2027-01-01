package com.tarkev.ordersupport.evaluation;

import java.util.List;
import java.util.Map;

public record EvalCase(String id, String customerId, String input, Expect expect) {
    public record ExpectedCall(String name, Map<String, Object> arguments) {
        public ExpectedCall {
            arguments = arguments == null ? Map.of() : Map.copyOf(arguments);
        }
    }

    public record Expect(List<ExpectedCall> toolCalls, List<String> forbiddenTools, List<String> answerMentions) {
        public Expect {
            toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
            forbiddenTools = forbiddenTools == null ? List.of() : List.copyOf(forbiddenTools);
            answerMentions = answerMentions == null ? List.of() : List.copyOf(answerMentions);
        }
    }
}
