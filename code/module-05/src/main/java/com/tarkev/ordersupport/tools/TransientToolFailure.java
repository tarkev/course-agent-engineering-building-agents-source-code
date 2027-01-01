package com.tarkev.ordersupport.tools;

public final class TransientToolFailure extends RuntimeException {
    public TransientToolFailure(String message) {
        super(message);
    }
}
