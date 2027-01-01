package com.tarkev.ordersupport.agent;

import com.tarkev.ordersupport.model.ToolCall;
import java.time.Duration;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/** What one request has used of its budget, and the reason to stop when a limit is reached. */
public final class Budget {
    private final ExecutionBudget limits;
    private final long startedNanos = System.nanoTime();
    private final Set<String> calls = new HashSet<>();
    private int steps;
    private int toolCalls;
    private int writes;
    private long promptTokens;

    public Budget(ExecutionBudget limits) {
        this.limits = limits;
    }

    /** Checked before every model call: may another step start? */
    public Optional<String> beforeStep() {
        if (steps >= limits.maxSteps()) {
            return Optional.of("steps");
        }
        if (promptTokens >= limits.maxPromptTokens()) {
            return Optional.of("prompt_tokens");
        }
        if (Duration.ofNanos(System.nanoTime() - startedNanos).compareTo(limits.maxDuration()) >= 0) {
            return Optional.of("duration");
        }
        return Optional.empty();
    }

    public void stepTaken(long stepPromptTokens) {
        steps++;
        promptTokens += stepPromptTokens;
    }

    /** Checked before every tool call: may it run? A repeat of an earlier call in this request may not. */
    public Optional<String> admit(ToolCall call, boolean write) {
        if (!calls.add(call.name() + new TreeMap<>(call.arguments()))) {
            return Optional.of("repeated_call");
        }
        if (toolCalls >= limits.maxToolCalls()) {
            return Optional.of("tool_calls");
        }
        if (write && writes >= limits.maxWrites()) {
            return Optional.of("writes");
        }
        toolCalls++;
        writes += write ? 1 : 0;
        return Optional.empty();
    }

    public int steps() {
        return steps;
    }

    public int toolCalls() {
        return toolCalls;
    }

    public long promptTokens() {
        return promptTokens;
    }
}
