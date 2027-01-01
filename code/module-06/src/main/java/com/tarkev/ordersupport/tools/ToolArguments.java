package com.tarkev.ordersupport.tools;

import java.util.Map;
import java.util.regex.Pattern;

public final class ToolArguments {
    private static final Pattern ORDER_ID = Pattern.compile("[0-9]{4}");

    private ToolArguments() {
    }

    public static String orderId(Map<String, Object> arguments) {
        if (!(arguments.get("orderId") instanceof String id) || !ORDER_ID.matcher(id).matches()) {
            throw new InvalidArguments("orderId must be a four-digit order number as the customer wrote it; got "
                    + arguments.get("orderId") + ". Ask the customer for the order number.");
        }
        return id;
    }

    public static String text(Map<String, Object> arguments, String name, int maxLength) {
        if (!(arguments.get(name) instanceof String value) || value.isBlank()) {
            throw new InvalidArguments(name + " is required.");
        }
        if (value.length() > maxLength) {
            throw new InvalidArguments(name + " must be at most " + maxLength + " characters.");
        }
        return value.strip();
    }
}
