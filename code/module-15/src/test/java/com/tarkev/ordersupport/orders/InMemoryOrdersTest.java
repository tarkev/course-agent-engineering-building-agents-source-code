package com.tarkev.ordersupport.orders;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class InMemoryOrdersTest {
    private final InMemoryOrders orders = new InMemoryOrders();

    @Test
    void listsOnlyTheCustomersOwnOrdersNewestFirst() {
        assertEquals(List.of("1043", "1042", "1044", "1045"),
                orders.ordersOf("C-100").stream().map(Order::id).toList());
        assertEquals(List.of("2001"), orders.ordersOf("C-200").stream().map(Order::id).toList());
    }

    @Test
    void savesAChangedOrder() {
        var cancelled = orders.find("1043").orElseThrow();
        orders.save(new Order(cancelled.id(), cancelled.customerId(), OrderStatus.CANCELLED,
                cancelled.expectedDelivery(), null, cancelled.totalCents()));
        assertEquals(OrderStatus.CANCELLED, orders.find("1043").orElseThrow().status());
    }
}
