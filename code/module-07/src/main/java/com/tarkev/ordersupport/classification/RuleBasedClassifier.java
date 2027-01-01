package com.tarkev.ordersupport.classification;

import java.util.List;
import java.util.Locale;

public final class RuleBasedClassifier {
    private record Rule(SupportCategory category, List<String> phrases) {
    }

    private static final List<Rule> RULES = List.of(
            new Rule(SupportCategory.CANCELLATION, List.of("cancel")),
            new Rule(SupportCategory.REFUND, List.of("refund", "money back", "reimburse")),
            new Rule(SupportCategory.DELIVERY_PROBLEM, List.of("damaged", "broken", "torn", "never arrived")),
            new Rule(SupportCategory.ORDER_STATUS, List.of("where is", "status", "when will", "tracking")));

    public SupportCategory classify(String message) {
        String text = message.toLowerCase(Locale.ROOT);
        for (Rule rule : RULES) {
            for (String phrase : rule.phrases()) {
                if (text.contains(phrase)) {
                    return rule.category();
                }
            }
        }
        return SupportCategory.OTHER;
    }
}
