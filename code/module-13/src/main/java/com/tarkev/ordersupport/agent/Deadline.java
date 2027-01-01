package com.tarkev.ordersupport.agent;

import java.time.Duration;
import java.time.temporal.ChronoUnit;

/** The time a request has left, shared by every model call on the thread that handles it. */
public final class Deadline implements AutoCloseable {
    private static final ThreadLocal<Deadline> CURRENT = new ThreadLocal<>();

    private final long startedNanos = System.nanoTime();
    private long endNanos;

    private Deadline(Duration limit) {
        this.endNanos = startedNanos + limit.toNanos();
    }

    public static Deadline start(Duration limit) {
        var deadline = new Deadline(limit);
        CURRENT.set(deadline);
        return deadline;
    }

    /** Shortens the deadline to this total, counted from the start; never lengthens it. */
    public void narrowTo(Duration total) {
        endNanos = Math.min(endNanos, startedNanos + total.toNanos());
    }

    /** Time left for the current request; unlimited outside one. */
    public static Duration remaining() {
        var deadline = CURRENT.get();
        return deadline == null ? ChronoUnit.FOREVER.getDuration() : Duration.ofNanos(deadline.endNanos - System.nanoTime());
    }

    @Override
    public void close() {
        CURRENT.remove();
    }
}
