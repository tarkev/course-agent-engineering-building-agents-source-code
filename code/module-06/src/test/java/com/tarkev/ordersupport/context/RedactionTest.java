package com.tarkev.ordersupport.context;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class RedactionTest {
    @Test
    void removesCardNumbersBankAccountsAndEmailAddresses() {
        var result = Redaction.apply("Card 4111 1111 1111 1111, IBAN DE89 3704 0044 0532 0130 00, mail jane.doe@example.com.");

        assertEquals("Card [card number removed], IBAN [bank account removed], mail [email removed].", result.text());
        assertEquals(3, result.removed());
    }

    @Test
    void leavesOrderIdsDatesAmountsAndNonCardNumbersAlone() {
        String message = "Order 1044, delivered 2026-10-10, 89.90 EUR; reference 1234 5678 9012 3456.";

        var result = Redaction.apply(message);

        assertEquals(message, result.text(), "the reference fails the Luhn check, so it is not a card number");
        assertEquals(0, result.removed());
    }
}
