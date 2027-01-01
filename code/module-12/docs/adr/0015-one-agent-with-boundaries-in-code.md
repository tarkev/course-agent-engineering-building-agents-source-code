# ADR 0015: One Agent, With Its Boundaries in Code

Status: accepted · Date: 2026-10-27

## Context

Mixed questions (an order and a policy) fail, and support operations proposed specialist agents behind an orchestrator. On ten questions, four runs (10.01): one agent 7/10 every run at 3.1 model calls; the orchestrator 5 to 6 at 4.5, its failures all facts lost at handoffs. Parallel workers saved no time on one model server, and handing over facts gave no reliable gain (10.02). Faults in the policy side were contained alike by both shapes; with the model down, the orchestrator answered nothing (10.03). The single agent's worst failure was a boundary: three of four questions about returning started a return (10.04).

## Options

1. One agent, with its boundaries fixed in code.
2. An orchestrator with specialist workers.
3. One agent plus a function call with a prompt that decides whether a return was asked for.

## Decision

Option 1. A return starts only when the message states the wish and is not a question (`WriteGuard`); the 30-day window is checked in the tool (`RefundPolicy.returnable`).

## Consequences

* Questions about returning get a proposal; the customer confirms with the order number.
* Answering "can I still return it?" needs the window's end in the order's record, a computed field, not an agent.
* A new agent comes with `evals/architecture/questions.json` run before and after.

## Rejected Alternative and Why

Option 2: fewer right answers, more calls, a new single point of failure, and the failure it was to fix is fixed without it. Option 3: a decision about authority would rest on the model that made it wrongly.

What would change it: a part with different users or permissions (warehouse staff, an inspector), or a context the one agent cannot hold, measured on the architecture set.
