package com.tarkev.ordersupport.model;

import io.opentelemetry.api.trace.Span;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

/**
 * A second provider behind the first (13.03). After {@code failuresToOpen} failed calls in a row the primary is
 * skipped for {@code coolDown} (the circuit is open), so an outage stops costing each request a timeout; then one call
 * tries it again. The fallback gets only the requests {@code fallbackMay} allows; for the rest the caller's ladder
 * answers. Every reply names its model, so traces, metrics and the ledger show which provider answered.
 */
public final class FallbackModelClient implements ModelClient {
    private final ModelClient primary;
    private final ModelClient fallback;
    private final int failuresToOpen;
    private final Duration coolDown;
    private final Clock clock;
    private final Predicate<ModelRequest> fallbackMay;
    private final AtomicInteger failures = new AtomicInteger();
    private volatile Instant openUntil = Instant.MIN;
    private final AtomicBoolean trial = new AtomicBoolean();

    public FallbackModelClient(ModelClient primary, ModelClient fallback, Predicate<ModelRequest> fallbackMay,
            int failuresToOpen, Duration coolDown, Clock clock) {
        this.primary = primary;
        this.fallback = fallback;
        this.failuresToOpen = failuresToOpen;
        this.coolDown = coolDown;
        this.clock = clock;
        this.fallbackMay = fallbackMay;
    }

    @Override
    public Reply chat(ModelRequest request) {
        Span span = Span.current();
        if (clock.instant().isBefore(openUntil)) {
            return fallback(request, "circuit_open");
        }
        boolean halfOpen = failures.get() >= failuresToOpen;
        if (halfOpen && !trial.compareAndSet(false, true)) {
            return fallback(request, "circuit_trial");   // another call is finding out whether the primary is back
        }
        try {
            Reply reply = primary.chat(request);
            failures.set(0);
            span.setAttribute("model.provider", "primary");
            return reply;
        } catch (ModelUnavailable e) {
            if (e.reason().equals("deadline")) {
                throw e;   // the request ran out of time, not the provider: the fallback would have none either
            }
            if (failures.incrementAndGet() >= failuresToOpen) {
                openUntil = clock.instant().plus(coolDown);
                span.addEvent("model.circuit_opened");
            }
            return fallback(request, e.reason());
        } finally {
            if (halfOpen) {
                trial.set(false);
            }
        }
    }

    private Reply fallback(ModelRequest request, String reason) {
        Span.current().setAttribute("model.fallback_reason", reason);
        if (!fallbackMay.test(request)) {
            Span.current().setAttribute("model.provider", "none");
            throw new ModelUnavailable(reason, null);
        }
        Span.current().setAttribute("model.provider", "fallback");
        return fallback.chat(request);
    }
}
