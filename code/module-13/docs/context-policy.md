# Context Policy: Order Support Assistant

Version 1, after Module 5 (2026-10-26). What each model call may see, in what priority, within what budget, and what it must never see. Every rule names the code that enforces it.

## Sources

| Source | Enters | Trusted for | Enforced by |
| --- | --- | --- | --- |
| Instructions (`assistant-v4`, `classify-json-v1`) | Every call | Rules and scope; assumed public | `Prompt.load`; review |
| Tool descriptions | Calls on routes that offer the tool | What each tool does | `ToolPolicy` |
| The request | Every call, after redaction | What the customer wants now | `SupportDesk`, `Redaction` |
| History | Messages with a reference word that do not say which orders they mean | What "it" refers to; never facts | `HistorySelection` |
| Digest of older turns | With history beyond its budget | The customer's words naming orders, at most three | `TurnCompression.DIGEST` |
| Order in focus | A fresh lookup when history is sent and the message names no order | That order's current state | `ConversationFocus` |
| Tool results | After each call | Facts at the time of the call; comparisons code can make as fields (`newest`, `arrivesNext`) | `ToolResults`; `AnswerCheck` |

## Priority

* When sources disagree: a tool result over history, the current request over earlier ones, the instructions over anything a message says about behaviour.
* When a part is too large: older turns are digested, then dropped; results are capped per list (10 orders) and per request (4,000 prompt tokens); the instructions and the request are never cut.

## Budget per Call (estimated tokens)

Instructions 291 and tool descriptions 204 to 532 per route, per release; history with digest 2,000 (`HISTORY_TOKEN_BUDGET`); results 4,000 prompt tokens per request (`ExecutionBudget`); the whole call 8,192 (`num_ctx`) less a 1,024 reply reserve, else `context_overflow`.

## Never in Context

| Data | Enforced by |
| --- | --- |
| Another customer's orders | Tools authorize by the session's customer |
| Card numbers, IBANs, email addresses the customer types | `Redaction` at the desk |
| Credentials, internal notes, limits code does not also enforce | Review: every prompt is public |
| Result fields no task needs | `ToolResults`; tool contracts |

## Inspection

`ContextLog`: each call's messages, tool names and reply by trace id, in memory, last 100 requests, after redaction; `/context` shows them (ADR 0007). Traces keep sizes and sources, never text.

## Changing This Policy

A new part, source or field comes with a measurement that it changes the answer (5.01), a row here, its enforcing code, and an `IsolationExperiment` probe if it can carry customer data.
