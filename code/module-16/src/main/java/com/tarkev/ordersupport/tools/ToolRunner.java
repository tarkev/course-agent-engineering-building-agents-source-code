package com.tarkev.ordersupport.tools;

import com.tarkev.ordersupport.model.ToolCall;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public final class ToolRunner {
    static final String FAILED = "The tool failed. Tell the customer you could not complete this right now "
            + "and that the support team will follow up.";

    private final Tracer tracer;
    static final Duration TIMEOUT = Duration.ofSeconds(2);
    static final int READ_ATTEMPTS = 2;
    /** Read by the model and, when a request stops after the write, by the customer: no instructions in it (16.02). */
    static final String UNKNOWN = "The shop's order system did not confirm this in time, so it is not known whether it "
            + "happened. The support team will check and reply.";
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final IdempotencyRecord idempotency = new IdempotencyRecord();

    public ToolRunner(Tracer tracer) {
        this.tracer = tracer;
    }

    public ToolResult run(ToolCall call, List<Tool> offered, ToolContext context) {
        Span span = tracer.spanBuilder("tool.call").setAttribute("tool.name", call.name())
                .setAttribute("tool.arguments", call.arguments().toString())
                .setAttribute("request.id", context.requestId()).startSpan();
        try (Scope ignored = span.makeCurrent()) {
            ToolResult result = dispatch(call, offered, context);
            span.setAttribute("tool.outcome", result.outcome());
            return result;
        } catch (InvalidArguments e) {
            span.setAttribute("tool.outcome", "invalid_arguments");
            return ToolResults.message("invalid_arguments", e.getMessage());
        } catch (RuntimeException e) {
            span.recordException(e);
            span.setStatus(StatusCode.ERROR);
            span.setAttribute("tool.outcome", "error");
            return ToolResults.message("error", FAILED);
        } finally {
            span.end();
        }
    }

    private ToolResult dispatch(ToolCall call, List<Tool> offered, ToolContext context) {
        var tool = offered.stream().filter(t -> t.spec().name().equals(call.name())).findFirst();
        if (tool.isEmpty()) {
            return ToolResults.message("not_offered", "There is no tool named " + call.name() + " for this request.");
        }
        @SuppressWarnings("unchecked")
        var declared = ((Map<String, Object>) tool.get().spec().parameters().get("properties")).keySet();
        var unexpected = new HashSet<>(call.arguments().keySet());
        unexpected.removeAll(declared);
        if (!unexpected.isEmpty()) {
            Span.current().setAttribute("tool.unexpected_arguments", String.join(",", unexpected));
        }
        var arguments = Map.copyOf(call.arguments());
        return tool.get().sideEffects() ? runOnce(tool.get(), arguments, context) : runWithRetry(tool.get(), arguments, context);
    }

    private ToolResult runWithRetry(Tool tool, Map<String, Object> arguments, ToolContext context) {
        for (int attempt = 1; ; attempt++) {
            Span.current().setAttribute("tool.attempts", attempt);
            try {
                return withTimeout(tool, arguments, context);
            } catch (TimeoutException | TransientToolFailure e) {
                Span.current().addEvent("tool.attempt_failed: " + e.getClass().getSimpleName());
                if (attempt == READ_ATTEMPTS) {
                    return ToolResults.message("error", FAILED);
                }
                pause(Duration.ofMillis(200));
            }
        }
    }

    private ToolResult runOnce(Tool tool, Map<String, Object> arguments, ToolContext context) {
        String key = context.requestId() + ":" + tool.spec().name() + ":" + new TreeMap<>(arguments);
        var earlier = idempotency.reserve(key);
        if (earlier.isPresent()) {
            Span.current().setAttribute("tool.idempotent_replay", true);
            return earlier.get();
        }
        try {
            ToolResult result = withTimeout(tool, arguments, context);
            idempotency.complete(key, result);
            return result;
        } catch (TimeoutException e) {
            return ToolResults.message("outcome_unknown", UNKNOWN);
        } catch (RuntimeException e) {
            idempotency.complete(key, ToolResults.message("error", FAILED));
            throw e;
        }
    }

    private ToolResult withTimeout(Tool tool, Map<String, Object> arguments, ToolContext context) throws TimeoutException {
        var future = executor.submit(Context.current().wrap(() -> tool.execute(context, arguments)));
        try {
            return future.get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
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
}
