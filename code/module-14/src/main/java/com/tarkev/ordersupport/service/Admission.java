package com.tarkev.ordersupport.service;

import io.opentelemetry.api.trace.Span;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** At most {@code slots} requests run at once; the rest wait in arrival order, at most {@code maxWait}, then are refused. */
public final class Admission {
    /** No slot within the wait: the caller retries later (503 with Retry-After). */
    public static final class Overloaded extends RuntimeException {
    }

    public interface Slot extends AutoCloseable {
        @Override
        void close();
    }

    private final int size;
    private final Semaphore slots;
    private final Duration maxWait;
    private final AtomicInteger waiting = new AtomicInteger();

    public Admission(int slots, Duration maxWait) {
        this.size = slots;
        this.slots = new Semaphore(slots, true);
        this.maxWait = maxWait;
    }

    public Slot enter() {
        long started = System.nanoTime();
        waiting.incrementAndGet();
        try {
            if (!slots.tryAcquire(maxWait.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new Overloaded();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Overloaded();
        } finally {
            waiting.decrementAndGet();
            Span.current().setAttribute("admission.wait_ms", (System.nanoTime() - started) / 1_000_000);
        }
        return slots::release;
    }

    public int waiting() {
        return waiting.get();
    }

    public int running() {
        return size - slots.availablePermits();
    }
}
