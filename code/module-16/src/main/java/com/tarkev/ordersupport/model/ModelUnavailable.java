package com.tarkev.ordersupport.model;

/** Every attempt at a model call failed; the caller falls back instead of failing the request. */
public final class ModelUnavailable extends RuntimeException {
    private final String reason;

    public ModelUnavailable(String reason, Throwable cause) {
        super("model unavailable: " + reason, cause);
        this.reason = reason;
    }

    public String reason() {
        return reason;
    }
}
