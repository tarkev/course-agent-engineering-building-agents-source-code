package com.tarkev.ordersupport.conversation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.tarkev.ordersupport.model.Message;
import java.util.List;
import org.junit.jupiter.api.Test;

class TurnCompressionTest {
    @Test
    void theDigestKeepsTheCustomersWordsAboutOrdersAndNothingElse() {
        var dropped = List.of(
                List.of(Message.user("Where is my lamp, order 1044?"), Message.assistant("Order 1044 was delivered on 2026-10-10.")),
                List.of(Message.user("What are your shipping costs?"), Message.assistant("I do not have information about that.")),
                List.of(Message.user("Is order 1043 still being prepared?"), Message.assistant("It is.")));

        var digest = TurnCompression.DIGEST.of(dropped);

        assertEquals(List.of("Earlier in this conversation the customer wrote: \"Where is my lamp, order 1044?\" "
                + "\"Is order 1043 still being prepared?\""), digest.stream().map(Message::content).toList());
        assertEquals(List.of(), TurnCompression.DIGEST.of(dropped.subList(1, 2)));
        assertEquals(List.of(), TurnCompression.DROP.of(dropped));
    }
}
