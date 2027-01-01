# ADR 0010: LangChain4j Owns the Wire to the Model, the Project Owns the Decisions

Status: accepted · Date: 2026-10-26 (ADR 0009 is yours, from 6.08)

## Context

Module 7 measured LangChain4j against each hand-built layer: chat memory (7.02: the project's selection and digest kept references 8/9 against 5/9), AI services for structured output (7.03: a schema derived from a record made the model write "null" as an order id 11 times in 20), tools in the framework's loop (7.04: 4 and 5 forbidden writes per run), debugging through it (7.05: no spans, no outcome without interceptors).

## Options

1. Keep the hand-built client.
2. LangChain4j behind `ModelClient` for every model call.
3. LangChain4j's AI services for the loop as well.

## Decision

Option 2: `LangChain4jModelClient`, configured explicitly (`numCtx`, `think(false)`, temperature 0, `maxRetries(0)`), with the project's own JSON schemas. The loop, the tools, `WriteGuard`, the budgets, the ladder, `Conversation`, `ClassificationParser` and the schemas stay the project's.

## Consequences

* Same task set, classification and chaos results as the hand-built client (7.06).
* `model.load_ms` is 0 on every span; cold starts are seen with `ollama ps` until it is restored.
* A LangChain4j upgrade is a change to the system: `WireCapture` (7.01) and the chaos run before it ships.
* The hand-built client stays for comparisons (`MODEL_CLIENT=ollama`) and the experiments of Modules 2 to 6.

## Rejected Alternative and Why

Option 3: the guard can only refuse inside a framework loop, the budget becomes a round-trip count, and the framework returned null for an empty answer. Option 1: about 120 lines of HTTP and JSON that the framework maintains as well.

What would change it: a provider the project must support that LangChain4j covers and the hand-built client does not (Module 13).
