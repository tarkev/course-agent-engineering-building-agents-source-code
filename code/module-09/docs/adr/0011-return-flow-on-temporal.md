# ADR 0011: The Return Flow Runs on Temporal

Status: accepted · Date: 2026-10-27 (supersedes the "workflow from Module 8" placeholder of ADR 0005)

## Context

A return lasts days: label, parcel, inspection, refund, with a warehouse and an inspector in the loop. Today it is handed to a person and recorded nowhere (8.01). The hand-built flow (8.03) checkpoints and resumes, but needs a sweep for resume, timers and visibility (10,000 open cases: 343 to 938 ms per sweep), and its own code for retries, events and versioning.

## Options

1. Hand-rolled: the 8.03 store plus a sweep, retries and events by hand.
2. A broker with delayed messages, and a case store beside it.
3. Temporal: the flow as a workflow, side effects as activities, events as Signals and Updates.

## Decision

Option 3, for the return flow only. Requests that finish inside one call (status, cancellations, refunds for damage) stay in the agent loop (ADR 0005).

## Consequences

* A Temporal service to run: the local dev server in `compose.yaml` now; a cluster or Temporal Cloud in production (Module 13).
* Workflow code must be deterministic: no clock, no randomness, no model or tool calls in it; those are activities (8.05).
* Side effects stay keyed: Temporal retries activities at least once, like 8.03's resume.
* Returns become visible as workflows, listable by status.

## Rejected Alternative and Why

Option 1: every missing row is engine code the project would own. Option 2: two systems whose consistency is the project's problem.

What would change it: a decision not to run another service, if Temporal Cloud is not an option and the team cannot operate a cluster (Module 13).
