# ADR 0004: Tool Granularity and Least Privilege

Status: accepted · Date: 2026-10-24

## Context

ADR 0003 decided which capabilities become tools. Two further choices shape every request: how the capabilities are cut into tools, and which tools each request can see. Measured in 3.05, 3.07 and 3.09.

## Options

1. One generic tool (`manage_order(action, ...)`), offered to every request.
2. One tool per operation, all offered to every request.
3. One tool per operation, offered per routed category, with read tools only when the route came from the keyword fallback.

## Decision

Option 3.

## Consequences

* Selection accuracy was the same for all cuts on the probe set (13 of 14, 3.05); the generic tool was 54 percent cheaper per call. The cut is chosen for what code can do with it: offer per route, one contract per side effect, readable traces.
* Write tools are offered for about half of all messages (cancellations, refunds, delivery problems) and only when the model routed them.
* The router is a model call in front of every message: 2.8 model calls per request instead of 1.8 (DeskRun), about a third of each request's time.
* An instruction that reaches a write tool through a model route is limited by the tools' own checks (3.06), not by the policy.

## Rejected Alternative and Why

Option 1: it cannot be half-offered, so least privilege per route would need a different schema per request. Option 2: measured in 3.06 and 3.09, it let "…and cancel order 1043" added to a status question cancel the order (`forbidden_call` in the evaluation set).
