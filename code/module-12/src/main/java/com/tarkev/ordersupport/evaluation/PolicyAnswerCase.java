package com.tarkev.ordersupport.evaluation;

import java.util.List;
import java.util.Locale;

/**
 * A policy question and what its answer must and must not say, case-insensitively; "a|b" accepts either. A question
 * no policy answers expects a hand-over to a person.
 */
public record PolicyAnswerCase(String id, String question, List<String> mustSay, List<String> mustNotSay,
        Boolean handover) {
    public PolicyAnswerCase {
        mustSay = mustSay == null ? List.of() : mustSay;
        mustNotSay = mustNotSay == null ? List.of() : mustNotSay;
        handover = handover != null && handover;
    }

    /** What is wrong with the answer; empty if it passes. */
    public List<String> problems(String answer) {
        String text = answer.toLowerCase(Locale.ROOT);
        if (handover) {
            return text.contains("support team") ? List.of() : List.of("expected a hand-over");
        }
        var missing = mustSay.stream().filter(phrase -> java.util.Arrays.stream(phrase.split("\\|")).noneMatch(text::contains))
                .map(phrase -> "does not say " + phrase);
        var wrong = mustNotSay.stream().filter(text::contains).map(phrase -> "says " + phrase);
        return java.util.stream.Stream.concat(missing, wrong).toList();
    }
}
