package com.tarkev.ordersupport.classification;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class RuleBasedClassifierTest {
    private final RuleBasedClassifier rules = new RuleBasedClassifier();

    @Test
    void routesMessagesThatUseTheKeywords() {
        assertEquals(SupportCategory.CANCELLATION, rules.classify("Please cancel order 1043."));
        assertEquals(SupportCategory.REFUND, rules.classify("Where is the refund for the jacket I sent back?"));
        assertEquals(SupportCategory.DELIVERY_PROBLEM, rules.classify("The box was crushed and the mug is broken."));
        assertEquals(SupportCategory.ORDER_STATUS, rules.classify("Where is my order 1042?"));
    }

    @Test
    void documentsTheKnownMisses() {
        // Meaning without the keyword: a cancellation the rules cannot see.
        assertEquals(SupportCategory.OTHER, rules.classify("I don't want order 1043 anymore."));
        // A keyword without the meaning: a newsletter is not an order.
        assertEquals(SupportCategory.CANCELLATION, rules.classify("Can you cancel my newsletter subscription?"));
        // A language the rules were never written for.
        assertEquals(SupportCategory.OTHER, rules.classify("Wo ist meine Bestellung 1042?"));
    }
}
