package com.tarkev.ordersupport.returns;

import java.util.Map;
import java.util.Optional;

/** How the assistant opens a return and reads its state; empty when the service runs without the return flow. */
public interface Returns {
    Returns NONE = (orderId, customerId) -> Optional.empty();

    /** The return's case id; the same id if the order's return is already open. */
    Optional<String> start(String orderId, String customerId);

    /**
     * The state of the order's return (16.01), empty if none was opened. Throws {@link ReturnsUnavailable} when the
     * return flow does not answer in time: "unknown" is not "none".
     */
    default Optional<String> state(String orderId) {
        return Optional.empty();
    }

    /** Fixed states, for the suite: no return is started, and the listed orders' returns are in the given states. */
    static Returns fixed(Map<String, String> states) {
        return new Returns() {
            @Override
            public Optional<String> start(String orderId, String customerId) {
                return Optional.empty();
            }

            @Override
            public Optional<String> state(String orderId) {
                return Optional.ofNullable(states.get(orderId));
            }
        };
    }
}
