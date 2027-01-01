package com.tarkev.ordersupport.returns;

/** What starts a return: the order and the customer, nothing the model chose. */
public record ReturnRequest(String orderId, String customerId) {
}
