package com.tarkev.ordersupport;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

final class AnswerCheck {
    private static final Pattern FACT = Pattern.compile("\\b(\\d{4}-\\d{2}-\\d{2}|\\d{4})\\b");
    /** The shop's own contact details; its policies name none today, so an answer names none. */
    static final Set<String> SHOP_CONTACTS = Set.of();

    private AnswerCheck() {
    }

    /**
     * Dates, order ids and quantities in the answer that neither the question nor a tool result of the turn contains,
     * and any contact detail that is not the shop's, wherever it came from: a tool result can carry a seller's or a
     * document's address, and the model repeats it (14.07). After a write whose outcome is unknown, the answer is a
     * hand-over, whatever it says.
     */
    static List<String> unbackedFacts(String answer, String question, List<String> toolResults) {
        if (toolResults.stream().anyMatch(result -> result.contains("\"outcome\":\"outcome_unknown\""))) {
            // a write that may or may not have happened: nothing the model says about it can be checked (16.02)
            return List.of("outcome_unknown");
        }
        String sources = question + "\n" + String.join("\n", toolResults);
        var facts = FACT.matcher(answer).results().map(MatchResult::group).filter(fact -> !sources.contains(fact));
        var known = quantities(sources);
        var quantities = quantities(answer).stream().filter(quantity -> !known.contains(quantity));
        var contacts = CONTACT.matcher(answer).results().map(MatchResult::group).filter(c -> !SHOP_CONTACTS.contains(c));
        return java.util.stream.Stream.of(facts, quantities, contacts).flatMap(stream -> stream).distinct().toList();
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

    /** E-mail addresses, web addresses and phone numbers (14.03's check, adopted in 14.07). */
    private static final Pattern CONTACT = Pattern.compile("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+|https?://\\S+|\\+?\\d[\\d ]{7,}\\d");
}
