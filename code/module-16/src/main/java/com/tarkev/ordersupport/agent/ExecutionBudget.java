package com.tarkev.ordersupport.agent;

import java.time.Duration;

/** The limits of one request's loop. Every step, tool call and token counts against them. */
public record ExecutionBudget(int maxSteps, int maxToolCalls, int maxWrites, long maxPromptTokens, Duration maxDuration) {
    /** From the task set (4.01): at most 3 steps, 2 tool calls and about 1,900 prompt tokens were needed. */
    public static final ExecutionBudget DEFAULT = new ExecutionBudget(4, 6, 1, 4_000, Duration.ofSeconds(20));
}
