package com.tarkev.ordersupport.agent;

import com.tarkev.ordersupport.model.ToolCall;
import java.util.Optional;

/** A write may only act on an order the customer named; otherwise the customer is asked to confirm. */
public final class WriteGuard {
    private WriteGuard() {
    }

    /** The proposal to put to the customer, or empty if the call may run. */
    public static Optional<String> confirmationNeeded(ToolCall call, String customerMessage) {
        Object orderId = call.arguments().get("orderId");
        if (!(orderId instanceof String id) || customerMessage.contains(id)) {
            return Optional.empty();
        }
        String action = switch (call.name()) {
            case "cancel_order" -> "cancel order " + id;
            case "request_refund" -> "request a refund for order " + id;
            default -> call.name() + " for order " + id;
        };
        return Optional.of("Do you want me to " + action + "? If so, reply with the order number, for example: \""
                + Character.toUpperCase(action.charAt(0)) + action.substring(1) + ".\"");
    }
}
