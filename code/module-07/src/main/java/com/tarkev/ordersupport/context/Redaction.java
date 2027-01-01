package com.tarkev.ordersupport.context;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Removes data no tool needs and whose leak costs most from a customer's message, before anything reads it. */
public final class Redaction {
    /** 13 to 19 digits, possibly grouped by spaces or hyphens; replaced only if the Luhn check passes. */
    private static final Pattern CARD = Pattern.compile("(?<![0-9])[0-9](?:[ -]?[0-9]){12,18}(?![0-9])");
    private static final Pattern IBAN = Pattern.compile("\\b[A-Z]{2}[0-9]{2}(?: ?[A-Z0-9]{4}){3,7}(?: ?[A-Z0-9]{1,3})?\\b");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    public record Result(String text, int removed) {
    }

    private Redaction() {
    }

    public static Result apply(String message) {
        int[] removed = {0};
        String text = CARD.matcher(message).replaceAll(match -> {
            boolean card = luhn(match.group().replaceAll("[ -]", ""));
            removed[0] += card ? 1 : 0;
            return Matcher.quoteReplacement(card ? "[card number removed]" : match.group());
        });
        text = IBAN.matcher(text).replaceAll(match -> {
            removed[0]++;
            return "[bank account removed]";
        });
        text = EMAIL.matcher(text).replaceAll(match -> {
            removed[0]++;
            return "[email removed]";
        });
        return new Result(text, removed[0]);
    }

    static boolean luhn(String digits) {
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            int digit = digits.charAt(digits.length() - 1 - i) - '0';
            if (i % 2 == 1) {
                digit = digit * 2 > 9 ? digit * 2 - 9 : digit * 2;
            }
            sum += digit;
        }
        return sum % 10 == 0;
    }
}
