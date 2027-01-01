package com.tarkev.ordersupport.conversation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.tarkev.ordersupport.context.HistorySelection;
import com.tarkev.ordersupport.model.TokenEstimate;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConversationTest {
    @Test
    void keepsTheNewestWholeTurnsThatFitTheBudget() {
        var conversation = new Conversation(70, HistorySelection.ALL, TurnCompression.DROP);
        conversation.record("Where is my order 1042?", "It has shipped.");
        conversation.record("And order 1043?", "It is being prepared and should ship by 2026-11-03.");
        conversation.record("Thanks!", "You are welcome.");

        var sent = conversation.recentTurns();

        assertEquals(List.of("And order 1043?", "It is being prepared and should ship by 2026-11-03.",
                "Thanks!", "You are welcome."), sent.stream().map(m -> m.content()).toList());
    }

    @Test
    void compressesTheDroppedTurnsWithinTheSameBudget() {
        var conversation = new Conversation(70);
        conversation.record("Where is my order 1042?", "It has shipped.");
        conversation.record("And order 1043?", "It is being prepared and should ship by 2026-11-03.");
        conversation.record("Thanks!", "You are welcome.");

        var sent = conversation.recentTurns();

        assertEquals(List.of("Earlier in this conversation the customer wrote: \"Where is my order 1042?\" \"And order 1043?\"",
                "Thanks!", "You are welcome."), sent.stream().map(m -> m.content()).toList());
        assertTrue(TokenEstimate.of(sent, List.of()) <= 70);
    }
}
