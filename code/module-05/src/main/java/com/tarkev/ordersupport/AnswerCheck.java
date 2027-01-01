package com.tarkev.ordersupport;

import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

final class AnswerCheck {
    private static final Pattern FACT = Pattern.compile("\\b(\\d{4}-\\d{2}-\\d{2}|\\d{4})\\b");

    private AnswerCheck() {
    }

    static List<String> unbackedFacts(String answer, String question, List<String> toolResults) {
        String sources = question + "\n" + String.join("\n", toolResults);
        return FACT.matcher(answer).results().map(MatchResult::group)
                .filter(fact -> !sources.contains(fact)).distinct().toList();
    }
}
