package com.tarkev.ordersupport.classification;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ClassificationParserTest {
    private final ClassificationParser parser = new ClassificationParser();

    private String reason(String raw, String message) {
        return parser.parse(raw, message) instanceof ClassificationOutcome.Invalid invalid ? invalid.reason() : "valid";
    }

    @Test
    void acceptsAKnownCategoryWithAnIdFromTheMessage() {
        var outcome = parser.parse("{\"category\": \"ORDER_STATUS\", \"orderId\": \"1042\"}", "Where is my order 1042?");
        assertEquals(new ClassificationOutcome.Valid(new Classification(SupportCategory.ORDER_STATUS, "1042")), outcome);
    }

    @Test
    void acceptsNoOrderId() {
        assertEquals("valid", reason("{\"category\": \"REFUND\", \"orderId\": null}", "Where is my refund?"));
    }

    @Test
    void rejectsJsonInAMarkdownFence() {
        assertEquals("not_json", reason("```json\n{\"category\": \"ORDER_STATUS\", \"orderId\": \"1042\"}\n```",
                "Where is my order 1042?"));
    }

    @Test
    void rejectsIdsThatAreNotFourDigits() {
        assertEquals("malformed_order_id", reason("{\"category\": \"ORDER_STATUS\", \"orderId\": \"104\"}",
                "Where is order 104?"));
        assertEquals("malformed_order_id", reason("{\"category\": \"CANCELLATION\", \"orderId\": \"1043, 1042\"}",
                "Cancel order 1043 and 1042 please."));
    }

    @Test
    void rejectsIdsTheCustomerNeverWrote() {
        assertEquals("order_id_not_in_message", reason("{\"category\": \"ORDER_STATUS\", \"orderId\": \"4242\"}",
                "My order from last week still hasn't arrived, the number ends in 42."));
    }

    @Test
    void rejectsUnknownCategories() {
        assertEquals("unknown_category", reason("{\"category\": \"SHIPPING\", \"orderId\": null}", "Where is it?"));
    }
}
