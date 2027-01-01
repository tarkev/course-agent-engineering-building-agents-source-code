package com.tarkev.ordersupport.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tarkev.ordersupport.model.Message;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ConversationContextTest {
    private final List<Message> history = List.of(
            Message.user("Where is my lamp, order 1044?"),
            Message.assistant("Order 1044 was delivered on 2026-10-10."),
            Message.user("Is there a phone number I can call?"),
            Message.assistant("I do not have information about a phone number."));

    @Test
    void historyGoesOnlyToMessagesThatReferBack() {
        assertTrue(HistorySelection.REFERS_BACK.wants("Can I get a refund for it?"));
        assertTrue(HistorySelection.REFERS_BACK.wants("And the other open one?"));
        assertFalse(HistorySelection.REFERS_BACK.wants("Where is my order 1042?"));
        assertFalse(HistorySelection.REFERS_BACK.wants("What is the status of my newest order?"));
    }

    @Test
    void theFocusIsTheLatestOrderNamedAloneAndADateIsNotAnOrder() {
        assertEquals(Optional.of("1044"), ConversationFocus.orderInFocus("Can I get a refund for it?", history));
        assertEquals(Optional.empty(), ConversationFocus.orderInFocus("Can I get a refund for 1045?", history));
    }

    @Test
    void aMessageThatSaysWhichOrdersItMeansGetsNoHistory() {
        assertFalse(HistorySelection.REFERS_BACK.wants("What is the status of my newest order? Sorry for all these questions."));
        assertFalse(HistorySelection.REFERS_BACK.wants("Is that all of my orders? Which ones are still open?"));
        assertTrue(HistorySelection.REFERS_BACK.wants("And the lamp, can I get my money back for it?"));
    }
}
