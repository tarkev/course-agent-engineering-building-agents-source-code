package com.tarkev.ordersupport.tools;

public final class InvalidArguments extends RuntimeException {
    public InvalidArguments(String message) {
        super(message);
    }
}
