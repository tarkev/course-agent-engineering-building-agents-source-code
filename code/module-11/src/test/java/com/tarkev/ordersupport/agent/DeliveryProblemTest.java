package com.tarkev.ordersupport.agent;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DeliveryProblemTest {
    @Test
    void recognisesALateOrMissingParcel() {
        assertTrue(DeliveryProblem.described("The tracking says delivered but there is no parcel."));
        assertTrue(DeliveryProblem.described("Order 1042 has not arrived yet. What can I do?"));
        assertTrue(DeliveryProblem.described("Tracking says delivered but there is nothing at my door."));
        assertTrue(DeliveryProblem.described("My package is missing."));
    }

    @Test
    void leavesOtherQuestionsToTheModel() {
        assertFalse(DeliveryProblem.described("Where is my parcel?"));
        assertFalse(DeliveryProblem.described("Where is my order 1042?"));
        assertFalse(DeliveryProblem.described("The lamp from order 1044 arrived broken. Do I have to send it back?"));
    }
}
