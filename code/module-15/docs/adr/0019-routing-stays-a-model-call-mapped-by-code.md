# ADR 0019: Routing Stays a Model Call That Code Maps to Capabilities

Status: accepted · Date: 2026-10-29

## Context

Every message costs one routing call before the agent loop: 693 ms median and 283 tokens on the suite's 63 messages
(`RoutingSplit`, 15.01). The route decides the tools, the budget and the deadline.

## Options

1. A routing call whose category code maps to tools, budgets and deadlines.
2. Routing merged into the agent loop: every tool offered, the model's first choice is the route.
3. Keyword rules first, the model for the rest.

## Decision

Option 1, unchanged since ADR 0002 and 3.07.

## Consequences

* About a fifth of a healthy answer's time is routing; the lever, if time matters more, is a smaller routing model,
  measured on the labelled set, not fewer boundaries.
* The model's routing errors (2 of 21 labelled; the conditional cancellations of the suite routed as status) cost a
  missing tool, never an extra one.

## Rejected Alternative and Why

Option 2: the model would decide which capabilities a request has. Option 3: 7 of the 39 messages the rules recognise
would get another route than the model's, and every rule route is read-only (3.07), so rule-routed writes go to a person.

What would change it: a rule set that routes the labelled messages as well as the model, measured.
