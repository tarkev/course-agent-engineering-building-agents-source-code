# Trace Model: Order Support Assistant

Version 1, 12.02 (2026-10-28). One trace per customer message. Read one with `Trajectory <traceId>`; check stored traces against the rules with `Trajectory --audit <minutes>`.

## Spans

| Span | Parent | Records | Answers |
| --- | --- | --- | --- |
| `http post /conversations/{conversationId}/messages` | none | method, URI, status (Spring) | Did the message reach the service? |
| `conversation.load` | HTTP | `conversation.turns_loaded`, `conversation.owner_mismatch` | Which history was read? |
| `support.request` | HTTP | `routing.category`, `routing.source`, `context.redactions`, `budget.deadline_ms`, `answer.hands_over` | Where was it routed, and was the customer sent to a person? |
| `routing`, `classification` | `support.request` | `prompt.id`, `classification.outcome`, `model.prompt_tokens`, `model.unavailable_reason` | Did the model route it? |
| `assistant.request` | `support.request` | `customer.id`, `tools.offered`, `context.order_in_focus`, `context.policy_prefetched`, `agent.steps`, `budget.*`, `agent.proposed`, `assistant.outcome`, `assistant.unbacked_facts` | What did the agent do, and how did it end? |
| `agent.step` | `assistant.request` | `agent.step`, `agent.decision` | What did the model decide at this step? |
| `model.call` | `agent.step` | `model.name`, `model.prompt_tokens`, `model.output_tokens`, `model.stop_reason`, `model.attempts`, `model.unavailable_reason`, `context.*_tokens` | One call to the model, retries included |
| `tool.call` | `agent.step`, or `assistant.request` for code's lookups | `tool.name`, `tool.arguments`, `tool.outcome`, `tool.attempts`, the tool's own attributes | One tool call and its outcome |
| `retrieval.search`, `embedding.call` | `tool.call` (`search_policy`) | `retrieval.results`, `retrieval.top_score`, `embedding.purpose` | Which policy sections were found? |
| `return.activity` | none: its own trace | `activity.name`, `activity.outcome`, `return.case_id` | A return step on Temporal, joined to the request by `return.case_id` |

## Rules

1. One trace per customer message, rooted at the HTTP span; work on another thread is given the context (10.02).
2. Every call to the model is a `model.call` or `classification` span with its prompt tokens, or the reason it has none.
3. Every tool call, the model's or code's, goes through `ToolRunner` and ends with `tool.outcome`.
4. Every request ends with `assistant.outcome` and `answer.hands_over`.
5. No message or answer text in spans; the context log keeps it (ADR 0007). Open: `tool.arguments` holds a refund reason in the customer's words.
6. An attribute is set only when its value is known. Known exception: `model.load_ms` is 0 through LangChain4j (7.06).

## Names

The project's own names. The OpenTelemetry GenAI conventions are in Development status (October 2026); where a tool needs them, the mapping is:

| Project | GenAI convention |
| --- | --- |
| `model.call` | span `chat {gen_ai.request.model}` |
| `model.name` | `gen_ai.request.model` |
| `model.prompt_tokens`, `model.output_tokens` | `gen_ai.usage.input_tokens`, `gen_ai.usage.output_tokens` |
| `model.stop_reason` | `gen_ai.response.finish_reasons` |
| `tool.call`, `tool.name` | span `execute_tool {gen_ai.tool.name}`, `gen_ai.tool.name` |

## Changes

* 12.03: `routing.category` is copied to every span below `support.request` (`RequestDimensions`); `prompt.id` on `model.call`; `service.version` on every span from `ASSISTANT_RELEASE`. `model.load_ms` is no longer set (rule 6); `model.idle_ms`, the time since the previous model call, points at a cold start instead.
* 12.06: `policy.refresh`, a root span for the index refresh at start, with `policy.directory`, `policy.chunks_embedded`, `policy.chunks_dropped`; its `embedding.call` spans are its children. `retrieval.indexed_at` on `retrieval.search`: when each document found entered the index.
