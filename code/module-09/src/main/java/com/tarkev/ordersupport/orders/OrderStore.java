package com.tarkev.ordersupport.orders;

import java.util.List;
import java.util.Optional;

public interface OrderStore {
    Optional<Order> find(String orderId);

    List<Order> ordersOf(String customerId);

    void save(Order order);

    /** What the order contains, as the customer would name it: "desk lamp". None if the store does not know. */
    default List<String> items(String orderId) {
        return List.of();
    }
}
