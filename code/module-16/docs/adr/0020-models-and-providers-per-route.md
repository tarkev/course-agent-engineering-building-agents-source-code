# ADR 0020: One Model for Every Route; the Fallback on Independent Capacity

Status: accepted · Date: 2026-10-29

## Context

`ModelProfile` on the suite (15.03): `gemma4:e2b` 55 of 63, median 2.4 s, 0.39 USD per 1,000 messages at the
reference price; `qwen3:8b` 45 of 63, median 5.0 s, 0.40 USD. On the write routes 33 of 38 against 24 of 37.

## Options

1. `gemma4:e2b` for every route; `qwen3:8b` the fallback for reads (ADR 0017).
2. `qwen3:8b` for the routes that write.
3. A hosted model as the primary.

## Decision

Option 1. The fallback runs on capacity that does not share the primary's machine: a second machine, or a hosted
model that has passed the suite's read cases and both injection sets, under terms that allow customer messages.

## Consequences

* Tokens do not decide between local models here; quality per route and latency against the deadlines do.
* Capacity, not money, limits the assistant: plan machines from 13.07's note, with the fallback's own.
* Any model or provider change reruns `ModelProfile` and the gates; the result goes in the ledger.

## Rejected Alternative and Why

Option 2: the larger model passes fewer write cases and its worst requests exceed the 12-second deadline.

What would change it: a hosted or local model that passes the gate on every route; then cost per correct answer
and the data terms decide, and option 3 is measured with `ModelProfile` like the others.
