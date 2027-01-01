package com.tarkev.ordersupport.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class FactsAnswerTest {
    @Test
    void codeWritesOneSentencePerOrderFoundAndNothingForAMiss() {
        assertEquals(Optional.of("Order 1042 has shipped, expected on 2026-10-27. I can't add more right now; a member of "
                + "the support team will reply if you need anything else."), FactsAnswer.from(List.of(
                "{\"outcome\":\"found\",\"orderId\":\"1042\",\"status\":\"SHIPPED\",\"open\":true,\"expectedDelivery\":\"2026-10-27\"}")));
        assertEquals(Optional.empty(), FactsAnswer.from(List.of("{\"outcome\":\"not_found\",\"message\":\"No order 9999.\"}")));
    }

    @Test
    void aPolicySearchIsNotAnOrder() {
        assertEquals(Optional.empty(), FactsAnswer.from(List.of(
                "{\"outcome\":\"found\",\"sections\":[{\"section\":\"delivery-problems#A Late Parcel\",\"text\":\"...\"}]}")));
    }
}
