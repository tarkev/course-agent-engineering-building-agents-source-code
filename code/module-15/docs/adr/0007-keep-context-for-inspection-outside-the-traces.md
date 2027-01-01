# ADR 0007: Keep Each Request's Context for Inspection, Outside the Traces

Status: accepted · Date: 2026-10-26 (ADR 0006 is yours, from 4.07)

## Context

"What is the status of my newest order? Sorry for all these questions." was answered with 1044 in three of three runs. The trace showed history and a lookup of 1044, not the word that let them in. Traces hold no message text.

## Options

1. Each model call's messages as span events or attributes.
2. Sizes and sources in the traces only; reproduce failures by rerunning them.
3. A context log beside the traces: messages, tool names and reply per call, by trace id, in memory for the last 100 requests, after redaction.

## Decision

Option 3, read with `ContextView` (`/context`).

## Consequences

* Context failures are diagnosed from what the model received.
* One more sink of customer text: redacted, bounded, per process, lost on restart.
* The horizon is counted in requests: at 2,000 requests a day, 100 is about 70 minutes. An older failure has only its trace.
* Each instance keeps its own log; the view must ask the one that served the trace (Module 13).

## Rejected Alternative and Why

Option 1: traces are exported, kept for days and read by everyone who operates the system. Option 2: a rerun is another run, with another store, conversation and model choice.

What would change it: durable conversations (Module 8) and complaints that arrive days later, which need a store with retention and access rules.
