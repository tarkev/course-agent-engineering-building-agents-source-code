package com.tarkev.ordersupport.model;

/** The model server could not be reached or answered with an error; status 0 means no HTTP response. */
public final class ModelCallFailed extends RuntimeException {
    private final int status;

    public ModelCallFailed(int status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    /**
     * Worth another attempt at the same provider: no response at all, or a server error. Not a rate limit (429):
     * asking again a moment later meets the same limit and counts against it (13.03).
     */
    public boolean transientFailure() {
        return status == 0 || status >= 500;
    }

    public int status() {
        return status;
    }
}
