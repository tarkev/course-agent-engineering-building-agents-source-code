package com.tarkev.ordersupport.returns;

/** Temporal did not answer within the caller's deadline; whether the call took effect is not known. */
public final class ReturnsUnavailable extends RuntimeException {
    public ReturnsUnavailable(String message, Throwable cause) {
        super(message, cause);
    }
}
