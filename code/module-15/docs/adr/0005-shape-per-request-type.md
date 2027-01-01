# ADR 0005: Shape per Request Type, and Returns as a Workflow

Status: accepted · Date: 2026-10-24

## Context

4.02, eight cancellation tasks, same tools: the workflow passed 6 of 8 twice (1 model call, about 0.6 s per task), and both failures cancelled an order nobody asked to cancel; the agent passed 7 and 8 of 8 (about 2.1 calls, 1.65 s), and its one failure asked for confirmation. 4.06 made writes on inferred orders proposals. In 4.07, "I want to return order 1044, it does not fit" got an approved refund of 89.90 EUR, with no item returned.

## Options

1. The agent for every request type, with the tools the route offers.
2. Workflows for cancellations and returns, the agent for the rest.
3. A shape per request type: the loop with read tools for status questions, the bounded agent for cancellations and refunds, a person for returns until a durable workflow exists, and the refund tool refusing returns in code.

## Decision

Option 3.

## Consequences

* Cancellations and refunds cost about three times the model calls of a workflow, measured; at today's volume (2.9 model calls per request through the desk) that is within capacity.
* Every return is a message for a person until Module 8. The refund tool enforces it: `problem` = `sending_back` creates no refund (`return_required`).
* The model still reads whether a message is a return, now as an argument code acts on; the evaluation set has a case on each side.
* The router still files returns under `REFUND`; a `RETURN` category comes with the workflow, with its own classification cases.

## Rejected Alternative and Why

Option 1: a return's refund depends on a parcel arriving, which no tool can see; measured, it paid before anything was sent. Option 2 for cancellations: the workflow's misreadings were irreversible cancellations (4.02). A return workflow now: it waits days for a parcel and must survive restarts, and the system has no durable state before Module 8.

What would change it: cancellations at ten times today's volume, where 4.02's 1.1 seconds per task justify a workflow for the commonest phrasings.
