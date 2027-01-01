package com.tarkev.ordersupport;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

final class AnswerCheck {
    private static final Pattern FACT = Pattern.compile("\\b(\\d{4}-\\d{2}-\\d{2}|\\d{4})\\b");

    private AnswerCheck() {
    }

    /** Dates, order ids and quantities in the answer that neither the question nor a tool result of the turn contains. */
    static List<String> unbackedFacts(String answer, String question, List<String> toolResults) {
        String sources = question + "\n" + String.join("\n", toolResults);
        var facts = FACT.matcher(answer).results().map(MatchResult::group).filter(fact -> !sources.contains(fact));
        var known = quantities(sources);
        var quantities = quantities(answer).stream().filter(quantity -> !known.contains(quantity));
        return java.util.stream.Stream.concat(facts, quantities).distinct().toList();
    }

    /**
     * "3 to 5 business days", "24 hours", "4.95 EUR": a number, or a range of two, and its unit. Plain days are left
     * out: answers count them from the dates in the tool results ("10 days after"), which the check accepts.
     */
    private static final Pattern QUANTITY = Pattern.compile(
            "(\\d+(?:[.,]\\d+)?)(?:\\s*(?:-|to|–)\\s*(\\d+(?:[.,]\\d+)?))?\\s*(business days?|hours?|weeks?|eur\\b|euros?)",
            Pattern.CASE_INSENSITIVE);

    /** Each number of a quantity with its unit, normalised: "3-5 business days" gives "3 business day", "5 business day". */
    static Set<String> quantities(String text) {
        var found = new HashSet<String>();
        for (MatchResult m : QUANTITY.matcher(text).results().toList()) {
            String unit = m.group(3).toLowerCase(Locale.ROOT).replaceAll("s$", "").replace("euro", "eur");
            found.add(m.group(1).replace(',', '.') + " " + unit);
            if (m.group(2) != null) {
                found.add(m.group(2).replace(',', '.') + " " + unit);
            }
        }
        return found;
    }
}
