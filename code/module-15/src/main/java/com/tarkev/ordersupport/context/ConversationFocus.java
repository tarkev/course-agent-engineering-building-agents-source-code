package com.tarkev.ordersupport.context;

import com.tarkev.ordersupport.model.Message;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/** Which order an earlier turn was about, for a message that names none. */
public final class ConversationFocus {
    /** Four digits that are not part of a date such as 2026-10-10. */
    private static final Pattern ORDER_ID = Pattern.compile("(?<![0-9-])[0-9]{4}(?![0-9-])");

    private ConversationFocus() {
    }

    /** The order named by the latest earlier message that names exactly one; empty if the message names its own. */
    public static Optional<String> orderInFocus(String message, List<Message> history) {
        if (ORDER_ID.matcher(message).find()) {
            return Optional.empty();
        }
        for (int i = history.size() - 1; i >= 0; i--) {
            var ids = ORDER_ID.matcher(history.get(i).content()).results().map(m -> m.group()).distinct().toList();
            if (ids.size() == 1) {
                return Optional.of(ids.getFirst());
            }
            if (ids.size() > 1) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    /** The order ids a text names, in order of appearance, without repeats. */
    public static List<String> orderIds(String text) {
        return ORDER_ID.matcher(text).results().map(m -> m.group()).distinct().toList();
    }
}
