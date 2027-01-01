package com.tarkev.ordersupport.orders;

import java.util.List;
import java.util.Optional;

public interface OrderStore {
    Optional<Order> find(String orderId);

    List<Order> ordersOf(String customerId);

    void save(Order order);
}
