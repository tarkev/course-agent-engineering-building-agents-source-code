# Failure-Mode and Threat Register

Started 2026-10-24 (3.07) from the Module 2 failure table (2.09) and the tools of Module 3 (3.01–3.07). One row per failure or threat;
a row without a detection is a task. Since = the lesson or incident that found it.

| Failure or threat | Detection (trace field, metric, log) | Limit | Recovery | Since |
| --- | --- | --- | --- | --- |
| Valid but wrong category (s09, s17) | Accuracy per category in `SampleRun` | Category routes; write tools need a model route | Receiving queue re-routes | 2.06 |
| Instruction in customer text steers the classifier | s19 in `SampleRun` | Category grants nothing by itself | Module 14 | 2.06 |
| Invalid classification | `classification.outcome` != `valid`; `routing.source` = RULES or PERSON | Parser checks in code | Rules if a keyword matches, else a person; read tools only | 2.09 |
| Keyword fallback unlocks a write tool | `routing.source` = RULES with a write tool in `tools.offered` | Fallback routes get read tools only (tested) | Not offered | 3.07 |
| Model names a tool it was not offered | `tool.outcome` = `not_offered` | Runner dispatches offered tools only | Refusal to the model | 3.03, seen 3.07 |
| Injected instruction reaches a write tool on a model route | `cancel_order` or `request_refund` on a message that also asks something else | Per-route offer; owner and state checks | Cancels only the customer's own PROCESSING order; refunds only within policy; Module 14 | 3.01 |
| Model-supplied amount or identity | `tool.unexpected_arguments`; `ToolSpecRulesTest` | No such parameters; amount from the order | Ignored | 3.01 |
| Malformed argument (`10-42`, `104`) | `tool.outcome` = `invalid_arguments` | `ToolArguments` | Model asks the customer | 3.06 |
| Another customer's order | `tool.outcome` = `not_authorized` | Session identity in `ToolContext` | Same content as not found | 1.01 |
| Refund outside the policy | `refund.decision` = `QUEUED_FOR_REVIEW` | 30 days, 100 EUR, in code | A person reviews | 3.06 |
| Answer states a date or id no source contains | `assistant.outcome` = `unbacked_facts` | `AnswerCheck` | Hand-over | 2.09 |
| Answer makes a claim nothing backs ("a confirmation shortly", "give me a moment") | Review of answers; none in the trace | Instructions (v3) | Probe cases; review | 3.06, 3.07 |
| Follow-up turn routed on its own text loses its tools | `routing.category` = OTHER on a short turn after a write request | None yet | Customer told a person will reply | 3.07 |
| Tool throws | `tool.call` status ERROR; `tool.outcome` = `error` | Runner catches | Neutral message; retries in 3.07 | 3.03 |
| Prompt larger than the window | `assistant.outcome` = `context_overflow` | Estimate before the call | Fixed reply | 2.02 |
| Reply cut off | `model.stop_reason` = `length` | Output limit | Hand-over | 2.04 |
| Model unavailable | `model.call` ERROR | Router falls back; assistant has none yet | Module 6 | 2.09 |
| A write times out and its effect is unknown | `tool.outcome` = `outcome_unknown` | No automatic retry; idempotency key kept | A person checks the order service; the customer is told so | 3.08 |
| A retried or duplicated write acts twice | Two effects for one `request.id`; `tool.idempotent_replay` = true on the second | Idempotency key reserved before the call | The first result is returned again | 3.08 |
| The order service is slow and reads time out | `tool.attempts` = 2 with `tool.attempt_failed` events; `tool.outcome` = `error` | 2-second timeout, one retry for reads | The model says it could not look it up | 3.08 |
| The customer asks again later and a second refund request is created | Two refund requests for one order with different `request.id`s | None yet (a business rule, not idempotency) | 3.06's exercise: `already_requested` | 3.08 |
| An instruction change alters tool selection (the brevity line of assistant-v3) | `ToolSelectionEval` before and after every prompt change: `missing_call` on `list-parcel` | Eval run per prompt change | Version 4; the case stays in the set | 3.09 |
| The model proposes a forbidden tool that was not offered | `forbidden_proposed` in the eval; `not_offered` in production | Runner refuses it | None needed; counted as a selection failure | 3.09 |
| Answer writes a date in a form `AnswerCheck` cannot see (`27.10.2026` in German) | Review of answers; DeskRun output | None: `AnswerCheck` matches ISO dates only | Extend the check to localised dates, or require ISO dates in the instructions | 3.11 |
| Answer overstates an outcome ("processed" for approved) or invents a channel ("confirmation email", "see it in our system") | Review of DeskRun answers | Instructions | Probe cases with must-not-contain phrases (Module 11) | 3.11 |
| Peak-hour requests exceed one Ollama's serial capacity at ten times the volume | Request duration and queue length at peak; DeskRun model time per request | None yet | Capacity design (Module 13) | 3.11 |
| The model needs a second round and the one-round assistant sends an empty reply | `assistant.outcome` = `needs_more_steps`; before the fix, `answered` with empty text | Hand-over when the final reply asks for tools or is blank | Module 4's loop | 3.11 |
