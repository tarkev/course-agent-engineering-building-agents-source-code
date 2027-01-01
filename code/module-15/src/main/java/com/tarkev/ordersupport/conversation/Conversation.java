package com.tarkev.ordersupport.conversation;

import com.tarkev.ordersupport.context.HistorySelection;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.TokenEstimate;
import java.util.ArrayList;
import java.util.List;

public final class Conversation {
    private final int historyTokenBudget;
    private final List<List<Message>> turns = new ArrayList<>();
    private final HistorySelection selection;
    private final TurnCompression compression;

    public Conversation(int historyTokenBudget) {
        this(historyTokenBudget, HistorySelection.REFERS_BACK);
    }

    public Conversation(int historyTokenBudget, HistorySelection selection) {
        this(historyTokenBudget, selection, TurnCompression.DIGEST);
    }

    public Conversation(int historyTokenBudget, HistorySelection selection, TurnCompression compression) {
        this.historyTokenBudget = historyTokenBudget;
        this.selection = selection;
        this.compression = compression;
    }

    public void record(String question, String answer) {
        turns.add(List.of(Message.user(question), Message.assistant(answer)));
    }

    public int turnCount() {
        return turns.size();
    }

    /** The newest whole turns within the budget, after whatever the older turns were compressed into. */
    public List<Message> recentTurns() {
        int cut = firstKept(historyTokenBudget);
        var compressed = compression.of(turns.subList(0, cut));
        if (!compressed.isEmpty()) {
            // the compressed turns take their share of the budget, which may push one more turn out
            int narrower = firstKept(historyTokenBudget - TokenEstimate.of(compressed, List.of()));
            if (narrower > cut) {
                cut = narrower;
                compressed = compression.of(turns.subList(0, cut));
            }
        }
        var sent = new ArrayList<Message>(compressed);
        turns.subList(cut, turns.size()).forEach(sent::addAll);
        return sent;
    }

    /** The recent turns, if this message needs them; otherwise none. */
    public List<Message> historyFor(String message) {
        return selection.wants(message) ? recentTurns() : List.of();
    }

    /** The index of the oldest turn that still fits when the newest turns are kept first. */
    private int firstKept(int budget) {
        int tokens = 0;
        int first = turns.size();
        while (first > 0) {
            int turnTokens = TokenEstimate.of(turns.get(first - 1), List.of());
            if (tokens + turnTokens > budget) {
                break;
            }
            tokens += turnTokens;
            first--;
        }
        return first;
    }

    /** One recorded turn: the customer's message and the answer they were sent. */
    public List<Message> turn(int index) {
        return turns.get(index);
    }
}
