package com.tarkev.ordersupport.orders;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

public final class DelayedOrderStore implements OrderStore {
    private final OrderStore delegate;
    private final Duration delay;

    public DelayedOrderStore(OrderStore delegate, Duration delay) {
        this.delegate = delegate;
        this.delay = delay;
    }

    private void pause() {
        try {
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public Optional<Order> find(String orderId) {
        pause();
        return delegate.find(orderId);
    }

    @Override
    public List<Order> ordersOf(String customerId) {
        pause();
        return delegate.ordersOf(customerId);
    }

    @Override
    public void save(Order order) {
        pause();
        delegate.save(order);
    }

    @Override
    public List<String> items(String orderId) {
        pause();
        return delegate.items(orderId);
    }
}
