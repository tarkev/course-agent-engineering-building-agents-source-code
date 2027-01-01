package com.tarkev.ordersupport.returns;

import java.util.Optional;

/** How the assistant opens a return; empty when the service runs without the return flow. */
public interface Returns {
    Returns NONE = (orderId, customerId) -> Optional.empty();

    /** The return's case id; the same id if the order's return is already open. */
    Optional<String> start(String orderId, String customerId);
}
