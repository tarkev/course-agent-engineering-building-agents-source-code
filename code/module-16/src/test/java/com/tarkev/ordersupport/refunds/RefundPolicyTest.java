package com.tarkev.ordersupport.refunds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tarkev.ordersupport.orders.Order;
import com.tarkev.ordersupport.orders.OrderStatus;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** The numbers the policies promise customers, written out: a change to a constant has to change this test too. */
class RefundPolicyTest {
    private static final LocalDate DELIVERED = LocalDate.of(2026, 10, 1);

    private static Order delivered(long totalCents) {
        return new Order("9001", "C-100", OrderStatus.DELIVERED, DELIVERED, DELIVERED, totalCents);
    }

    @Test
    void returnsAreAcceptedForThirtyDaysAfterDelivery() {
        assertTrue(RefundPolicy.returnable(delivered(1_000), DELIVERED.plusDays(30)));
        assertFalse(RefundPolicy.returnable(delivered(1_000), DELIVERED.plusDays(31)));
    }

    @Test
    void refundsUpToOneHundredEuroAreApprovedWithoutAPerson() {
        assertEquals(RefundPolicy.Decision.APPROVED, RefundPolicy.decide(delivered(10_000), DELIVERED));
        assertEquals(RefundPolicy.Decision.QUEUED_FOR_REVIEW, RefundPolicy.decide(delivered(10_001), DELIVERED));
    }
}
