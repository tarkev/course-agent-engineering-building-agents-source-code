package com.tarkev.ordersupport.refunds;

import com.tarkev.ordersupport.orders.Order;
import com.tarkev.ordersupport.orders.OrderStatus;
import java.time.LocalDate;
import java.util.List;

public final class RefundPolicy {
    public enum Decision { APPROVED, QUEUED_FOR_REVIEW }

    static final long AUTO_APPROVE_LIMIT_CENTS = 10_000;
    static final int AUTO_APPROVE_DAYS = 30;

    private RefundPolicy() {
    }

    public static boolean refundable(Order order) {
        return order.status() == OrderStatus.DELIVERED;
    }

    public static Decision decide(Order order, LocalDate today) {
        boolean recent = !order.deliveredOn().plusDays(AUTO_APPROVE_DAYS).isBefore(today);
        return recent && order.totalCents() <= AUTO_APPROVE_LIMIT_CENTS ? Decision.APPROVED : Decision.QUEUED_FOR_REVIEW;
    }

    /** The returns policy's window (policies/returns.md, Return Window), enforced here, not left to the model. */
    public static final int RETURN_DAYS = 30;

    public static boolean returnable(Order order, LocalDate today) {
        return order.deliveredOn() != null && !order.deliveredOn().plusDays(RETURN_DAYS).isBefore(today);
    }

    /**
     * The customer's word pays out once without a person: a customer who has been refunded before waits for review,
     * however small the amount (14.04). The shop's records keep this per period; the stand-in store per process.
     */
    public static Decision limitedToOneAutomatic(Decision decision, List<RefundRequest> customersEarlier) {
        boolean refundedBefore = customersEarlier.stream().anyMatch(request -> request.decision() == Decision.APPROVED);
        return decision == Decision.APPROVED && refundedBefore ? Decision.QUEUED_FOR_REVIEW : decision;
    }
}
