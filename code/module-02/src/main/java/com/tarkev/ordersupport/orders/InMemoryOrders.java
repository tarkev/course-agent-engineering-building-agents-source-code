package com.tarkev.ordersupport.orders;

import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

public final class InMemoryOrders {
    private final Map<String, Order> orders = Map.of(
            "1042", new Order("1042", "C-100", "SHIPPED", LocalDate.of(2026, 10, 27)),
            "1043", new Order("1043", "C-100", "PROCESSING", LocalDate.of(2026, 11, 3)),
            "2001", new Order("2001", "C-200", "DELIVERED", LocalDate.of(2026, 10, 20)));

    public Optional<Order> find(String orderId) {
        return Optional.ofNullable(orders.get(orderId));
    }
}
