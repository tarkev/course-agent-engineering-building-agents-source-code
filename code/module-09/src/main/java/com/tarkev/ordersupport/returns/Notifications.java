package com.tarkev.ordersupport.returns;

/** Messages to the customer; a key makes sending twice deliver once. */
public interface Notifications {
    void send(String key, String customerId, String message);
}
