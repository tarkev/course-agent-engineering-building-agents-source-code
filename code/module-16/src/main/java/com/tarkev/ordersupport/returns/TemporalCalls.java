package com.tarkev.ordersupport.returns;

import io.opentelemetry.context.Context;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/** A deadline on a call to Temporal, set by the caller (16.01): a paused server held staff reads past 15 s (15.02). */
public final class TemporalCalls {
    private static final ExecutorService EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

    private TemporalCalls() {
    }

    public static <T> T within(Duration deadline, Supplier<T> call) {
        Future<T> future = EXECUTOR.submit(Context.current().wrap(call::get));
        try {
            return future.get(deadline.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new ReturnsUnavailable("Temporal did not answer within " + deadline.toMillis() + " ms", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ReturnsUnavailable("interrupted", e);
        }
    }
}
