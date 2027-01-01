package com.tarkev.ordersupport.service;

import com.tarkev.ordersupport.conversation.Conversation;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Conversations by id, each belonging to the customer who started it (5.05's Your Decision, enforced here). */
public final class Conversations {
    private record Owned(String customerId, Conversation conversation) {
    }

    private final Map<String, Owned> byId = new ConcurrentHashMap<>();
    private final int historyTokenBudget;

    public Conversations(int historyTokenBudget) {
        this.historyTokenBudget = historyTokenBudget;
    }

    /** The conversation, started for this customer if new; empty if it belongs to someone else. */
    public Optional<Conversation> of(String conversationId, String customerId) {
        var owned = byId.computeIfAbsent(conversationId, id -> new Owned(customerId, new Conversation(historyTokenBudget)));
        return owned.customerId().equals(customerId) ? Optional.of(owned.conversation()) : Optional.empty();
    }
}
