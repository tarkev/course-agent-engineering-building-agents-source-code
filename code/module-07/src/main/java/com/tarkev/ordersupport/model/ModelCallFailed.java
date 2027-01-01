package com.tarkev.ordersupport.model;

/** The model server could not be reached or answered with an error; status 0 means no HTTP response. */
public final class ModelCallFailed extends RuntimeException {
    private final int status;

    public ModelCallFailed(int status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    /** Worth another attempt: no response at all, too many requests, or a server error. */
    public boolean transientFailure() {
        return status == 0 || status == 429 || status >= 500;
    }

    public int status() {
        return status;
    }
}
