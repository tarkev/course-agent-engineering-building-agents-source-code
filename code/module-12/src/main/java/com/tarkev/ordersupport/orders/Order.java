package com.tarkev.ordersupport.orders;

import java.time.LocalDate;

public record Order(String id, String customerId, OrderStatus status, LocalDate expectedDelivery,
        LocalDate deliveredOn, long totalCents) {
}
