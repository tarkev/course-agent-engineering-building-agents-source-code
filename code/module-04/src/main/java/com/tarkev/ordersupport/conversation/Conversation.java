package com.tarkev.ordersupport.conversation;

import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.TokenEstimate;
import java.util.ArrayList;
import java.util.List;

public final class Conversation {
    private final int historyTokenBudget;
    private final List<List<Message>> turns = new ArrayList<>();

    public Conversation(int historyTokenBudget) {
        this.historyTokenBudget = historyTokenBudget;
    }

    public void record(String question, String answer) {
        turns.add(List.of(Message.user(question), Message.assistant(answer)));
    }

    public int turnCount() {
        return turns.size();
    }

    public List<Message> recentTurns() {
        var kept = new ArrayList<List<Message>>();
        int tokens = 0;
        for (int i = turns.size() - 1; i >= 0; i--) {
            int turnTokens = TokenEstimate.of(turns.get(i), List.of());
            if (tokens + turnTokens > historyTokenBudget) {
                break;
            }
            tokens += turnTokens;
            kept.addFirst(turns.get(i));
        }
        return kept.stream().flatMap(List::stream).toList();
    }
}
