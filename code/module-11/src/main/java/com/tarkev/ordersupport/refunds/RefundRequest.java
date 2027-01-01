package com.tarkev.ordersupport.refunds;

public record RefundRequest(String id, String orderId, String customerId, long amountCents, String reason,
        RefundPolicy.Decision decision) {
}
