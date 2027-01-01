package com.tarkev.ordersupport.conversation;

import com.tarkev.ordersupport.context.ConversationFocus;
import com.tarkev.ordersupport.model.Message;
import java.util.List;

/** What the turns that no longer fit the history budget become. */
@FunctionalInterface
public interface TurnCompression {
    List<Message> of(List<List<Message>> dropped);

    /** Forget them. */
    TurnCompression DROP = dropped -> List.of();

    /**
     * Keep the customer's own words where they named an order, at most the last three messages. The assistant's
     * answers are not kept: the facts in them can be looked up again, and the customer's words cannot.
     */
    TurnCompression DIGEST = dropped -> {
        var named = dropped.stream().flatMap(List::stream)
                .filter(message -> message.role().equals("user"))
                .filter(message -> !ConversationFocus.orderIds(message.content()).isEmpty())
                .map(message -> "\"" + message.content() + "\"")
                .toList();
        if (named.isEmpty()) {
            return List.of();
        }
        var lastThree = named.subList(Math.max(0, named.size() - 3), named.size());
        return List.of(Message.system("Earlier in this conversation the customer wrote: " + String.join(" ", lastThree)));
    };
}
