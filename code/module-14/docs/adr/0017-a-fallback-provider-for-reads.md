# ADR 0017: A Fallback Provider for Routing and Reads Only

Status: accepted · Date: 2026-10-28

## Context

With the primary provider hanging, every request waited out its deadline and was answered by the degradation ladder: 56 of 63 replayed messages stopped, 7 degraded, a median of 12.0 s each (13.03). A second model, `qwen3:8b`, passed 48 of the suite's 63 cases against 56 for `gemma4:e2b`, in 1.9 times the time; it broke nine cases the primary passes, among them a refund routed as a delivery problem, a cancellation it announced and did not make, and a missed hand-over.

## Options

1. The degradation ladder only.
2. The fallback for every model call, behind a circuit breaker.
3. The fallback for routing and for requests that offer no write tool; the ladder for the rest.

## Decision

Option 3. `FallbackModelClient` skips the primary for 30 s after three failures in a row; the fallback receives only requests without `cancel_order` or `request_refund`. Configured by `OLLAMA_FALLBACK_MODEL` and `OLLAMA_FALLBACK_BASE_URL`; without them, the ladder alone.

## Consequences

* In the hanging-provider replay: median 3.8 s instead of 12.0, 13 model answers instead of none, 35 write requests handed to a person.
* The fallback's speed does not fit the primary's budgets: 9 of 25 read requests stopped or degraded at their deadline (open: budgets per provider).
* The fallback runs the suite with every release; its results are kept beside the primary's.
* Customer messages reach the fallback's provider during outages: its terms must allow what the primary's do (14.05).

## Rejected Alternative and Why

Option 2: 33 model answers in the same replay, from a model that has not passed the gate for writes, and the write routes' slower calls starved the reads (6 status questions answered instead of 9).

What would change it: a fallback that passes the release gate on the write cases, measured on the suite.
