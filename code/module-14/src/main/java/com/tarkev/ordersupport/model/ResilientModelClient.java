package com.tarkev.ordersupport.model;

import com.tarkev.ordersupport.agent.Deadline;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

/** A timeout on every model call, one retry for failures that may pass, and ModelUnavailable when none does. */
public final class ResilientModelClient implements ModelClient {
    private final ModelClient model;
    private final Duration timeout;
    private final int attempts;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    /** Less time than this left in the request: the attempt is not worth starting. */
    static final Duration MIN_ATTEMPT = Duration.ofMillis(500);
    private final AtomicLong lastCallEnded = new AtomicLong(System.nanoTime());

    public ResilientModelClient(ModelClient model, Duration timeout, int attempts) {
        this.model = model;
        this.timeout = timeout;
        this.attempts = attempts;
    }

    @Override
    public Reply chat(ModelRequest request) {
        // Ollama unloads a model after five idle minutes (its default keep-alive), so a long idle time before a slow
        // call points at a cold start; the load time itself does not reach us through LangChain4j (7.06)
        Span.current().setAttribute("model.idle_ms", (System.nanoTime() - lastCallEnded.get()) / 1_000_000);
        try {
            return withRetries(request);
        } finally {
            lastCallEnded.set(System.nanoTime());
        }
    }

    private Reply withTimeout(ModelRequest request, Duration timeout) throws TimeoutException {
        var future = executor.submit(Context.current().wrap(() -> model.chat(request)));
        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw e;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static void pause(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private Reply withRetries(ModelRequest request) {
        for (int attempt = 1; ; attempt++) {
            Span.current().setAttribute("model.attempts", attempt);
            String failure;
            RuntimeException cause;
            Duration left = Deadline.remaining();
            if (left.compareTo(MIN_ATTEMPT) < 0) {
                throw new ModelUnavailable("deadline", null);
            }
            Duration limit = left.compareTo(timeout) < 0 ? left : timeout;
            try {
                return withTimeout(request, limit);
            } catch (TimeoutException e) {
                failure = "timeout";
                cause = new IllegalStateException("no reply within " + limit.toMillis() + " ms", e);
            } catch (ModelCallFailed e) {
                if (!e.transientFailure()) {
                    throw new ModelUnavailable("status_" + e.status(), e);
                }
                failure = e.status() == 0 ? "unreachable" : "status_" + e.status();
                cause = e;
            }
            Span.current().addEvent("model.attempt_failed: " + failure);
            if (attempt == attempts) {
                throw new ModelUnavailable(failure, cause);
            }
            pause(Duration.ofMillis(250L * attempt));
        }
    }
}
