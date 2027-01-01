package com.tarkev.ordersupport.refunds;

import com.tarkev.ordersupport.orders.Order;
import com.tarkev.ordersupport.orders.OrderStatus;
import java.time.LocalDate;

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
}
