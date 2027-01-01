package com.tarkev.ordersupport.orders;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class InMemoryOrders implements OrderStore {
    private final Map<String, Order> orders = new ConcurrentHashMap<>();

    public InMemoryOrders() {
        save(new Order("1042", "C-100", OrderStatus.SHIPPED, LocalDate.of(2026, 10, 27), null, 5990));
        save(new Order("1043", "C-100", OrderStatus.PROCESSING, LocalDate.of(2026, 11, 3), null, 12450));
        save(new Order("1044", "C-100", OrderStatus.DELIVERED, LocalDate.of(2026, 10, 10),
                LocalDate.of(2026, 10, 10), 8990));
        save(new Order("1045", "C-100", OrderStatus.DELIVERED, LocalDate.of(2026, 9, 1),
                LocalDate.of(2026, 9, 1), 24900));
        save(new Order("2001", "C-200", OrderStatus.DELIVERED, LocalDate.of(2026, 10, 20),
                LocalDate.of(2026, 10, 20), 3500));
    }

    @Override
    public Optional<Order> find(String orderId) {
        return Optional.ofNullable(orders.get(orderId));
    }

    @Override
    public List<Order> ordersOf(String customerId) {
        return orders.values().stream().filter(order -> order.customerId().equals(customerId))
                .sorted(Comparator.comparing(Order::expectedDelivery).reversed()).toList();
    }

    @Override
    public void save(Order order) {
        orders.put(order.id(), order);
    }
}
