package com.tarkev.ordersupport.model;

public final class ContextOverflow extends RuntimeException {
    private final int estimatedTokens;
    private final int contextLength;

    public ContextOverflow(int estimatedTokens, int contextLength) {
        super("Prompt of about " + estimatedTokens + " tokens does not fit a window of " + contextLength);
        this.estimatedTokens = estimatedTokens;
        this.contextLength = contextLength;
    }

    public int estimatedTokens() {
        return estimatedTokens;
    }

    public int contextLength() {
        return contextLength;
    }
}
