package com.tarkev.ordersupport.returns;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** A stand-in for the shop's mail: sends each key once, and logs what it sent instead of mailing it. */
public final class LoggedNotifications implements Notifications {
    private static final Logger LOG = LoggerFactory.getLogger(LoggedNotifications.class);
    private final Map<String, String> sent = new ConcurrentHashMap<>();

    @Override
    public void send(String key, String customerId, String message) {
        if (sent.putIfAbsent(key, message) == null) {
            LOG.info("to {}: {}", customerId, message);
        }
    }

    public List<String> sent() {
        return List.copyOf(sent.values());
    }
}
