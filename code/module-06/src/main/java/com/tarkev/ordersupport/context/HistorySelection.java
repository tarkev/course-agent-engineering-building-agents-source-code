package com.tarkev.ordersupport.context;

import java.util.regex.Pattern;

/** Which messages get the conversation's history. */
public enum HistorySelection {
    ALL, NONE, REFERS_BACK;

    /** Words that point at something said before: pronouns, "the other", a message that starts with "and" or "what about". */
    private static final Pattern REFERENCE = Pattern.compile(
            "\\b(it|its|that|this|these|those|them|they|other|same|again)\\b|^\\s*(and|what about)\\b",
            Pattern.CASE_INSENSITIVE);
    /** Words with which a message says itself which of the customer's orders it means; tools find those, not history. */
    private static final Pattern NAMES_ITS_ORDERS = Pattern.compile(
            "\\b(newest|latest|oldest|most recent|last delivered)\\b|\\b(all|any|each) of my\\b|\\bmy (open |delivered )?orders\\b",
            Pattern.CASE_INSENSITIVE);

    public boolean wants(String message) {
        return switch (this) {
            case ALL -> true;
            case NONE -> false;
            case REFERS_BACK -> REFERENCE.matcher(message).find() && !NAMES_ITS_ORDERS.matcher(message).find();
        };
    }
}
