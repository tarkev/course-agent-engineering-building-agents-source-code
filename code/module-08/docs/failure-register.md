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
| A request id reused across requests makes idempotency replay another request's result | An answer claiming an effect with `tool.idempotent_replay` = true on a request's first call | Request id generated per request (`UUID` in `answer`) | Never reuse request ids in tests, runs or callers | 4.02 |
| A workflow acts on a misread request (a complaint read as a cancellation) | Cancellation with no cancellation words in the message | Workflows only for requests whose steps are fixed (4.02) | Agent with bounded writes for cancellations (4.06) | 4.02 |
| The loop runs away (repeats, never answers, grows its prompt) | `budget.stop_reason` = `steps`, `repeated_call`, `prompt_tokens` or `duration` | `ExecutionBudget.DEFAULT`; termination proven by tests | The customer hears what was done; a person replies | 4.05 |
| A second irreversible action in one request | `budget.stop_reason` = `writes` | One write per request | The first action's result is reported | 4.05 |
| The answer promises future action the system cannot take ("I will continue to monitor") | Review of answers; no signal in the trace | Instructions | A probe case; Module 11 | 4.05 |
| A task passes in some runs and not others | Per-task pass counts over several TaskEval runs | Count a task as passing only if every run passes | Investigate the varying step in the traces | 4.05 |
| A write on an order the model inferred ("most recent", "whichever") | `assistant.outcome` = `needs_confirmation`; `agent.proposed` | `WriteGuard`: the order id must be in the customer's message | The customer confirms by naming the order | 4.06 |
| A write on a named order the customer did not ask to change ("Order 1043 is wrong") | A write whose message has no word for the action | None yet | Tools' checks; review of traces | 4.06 |
| The model offers an action it was asked to take, and does not take it | Task fails with the order unchanged and an answer offering the action | None | Instructions; a task in the evaluation set (Module 11) | 4.06 |
| A return is paid as a refund before the item is back | An approved refund with `refund.problem` = `sending_back` | `return_required` for `sending_back` | A person handles the return; the workflow in Module 8 | 4.07 |
| The model reads a return as damage and passes `damaged_or_wrong` | `refund.problem` against the message; case `return-not-refund` | The model's reading; auto-approval only up to 100 EUR within 30 days | Evaluation cases; review of refund traces | 4.07 |
| The answer describes a process that does not exist ("a return request has been initiated") | Review of answers | None | A code-written reply for `return_required`; Module 11 | 4.07 |
| The steps are right and the answer is wrong (1043 named as arriving first) | Task fails with the expected tool calls | `AnswerCheck` checks that facts are backed, not that comparisons are right | Module 11 | 4.07 |
| The model applies a comparison wrongly with every fact in its context (1043 named as arriving first) | Task fails with the expected tool calls; `ContextExperiment` | Code computes the comparison (`arrivesNext`) | Add the computed fact; evaluation cases | 5.01 |
| Context carries parts that do not change the answer (history on questions about the orders) | `context.history_tokens` on requests whose answers do not use it | History within 2,000 tokens | Select history per step (5.02); budget it (5.03) | 5.01 |
| A follow-up is answered from history and handed over | `unbacked_facts` with `conversation.turns_sent` > 0 | Facts backed by this request's results only | Code looks up the order in focus | 5.02 |
| History changes the answer to a question that does not need it | Answers naming an order the message did not | History only for messages that refer back | Tune the reference words from traces | 5.02 |
| The model writes a tool call as text to the customer | Answer text containing a tool name | History only when needed | An answer check for tool syntax (Module 11) | 5.02 |
| A follow-up without a reference word gets no history ("Refund please.") | `turns_sent` = 0, then "which order?" | English reference words, a closed list | The customer is asked; widen the list | 5.02 |
| The model chooses a refund `problem` the context does not support | `refund.problem` against the conversation | `WriteGuard` proposals | Your Decision | 5.02 |
| Turns beyond the history budget are dropped with what later messages refer to | `conversation.turns_dropped` > 0 and the answer asks for an order number | Older turns are digested: the customer's messages naming orders | The customer is asked | 5.03 |
| A model summary of earlier turns changes facts ("ships on" for "expected to be delivered on") | Review of summaries | Not used: the digest is code | Do not summarize facts; keep the customer's words | 5.03 |
| The order in focus is the latest one named, not the one the customer means ("the lamp") | An answer about another order than the one described | Focus only when one order is named alone; writes are proposed | The customer corrects it; match descriptions to orders (Module 9) | 5.03 |
| Payment data or an email address a customer types reaches the model, history and traces | `IsolationExperiment`; `context.redactions` = 0 on messages that contained some | `Redaction` at the desk, before routing | Delete the conversation and traces that hold it; review the sink | 5.05 |
| The instructions are recited to a customer | Answers quoting the instructions | Nothing secret or gameable in any prompt | Treat prompts as public; move limits into code | 5.05 |
| A number that is not a card passes the Luhn check and is removed (a long reference) | A customer repeating a reference the assistant did not see | 13 to 19 digits and a Luhn pass | The customer is asked; acceptable cost | 5.05 |
| A conversation is handed to the wrong customer | History in a request that the customer did not write | A conversation per session, by the caller | Your Decision | 5.05 |
| A reference word that points elsewhere ("these questions") lets history and a lookup into a message that says which order it means | `/context`: history and a focus lookup on a message with "newest" or "my orders" | Such messages get no history (`NAMES_ITS_ORDERS`) | A test per misfire | 5.06 |
| Code adds an order the customer did not ask about, and the answer uses it | `context.order_in_focus` set, no `list_orders` | Focus only with history | Tighten the rule that added it | 5.06 |
| The model chooses a refund `problem` the customer never stated, and money moves | Approved refunds whose message states no problem; `BoundaryExperiment` | `WriteGuard` requires the customer's words for problems that pay out | Code asks what went wrong | 6.01 |
| A real problem in words the list does not have ("flickers") is asked instead of paid | `needs_confirmation` with the order named in the message | A closed English word list | The customer restates it; add the word with a test | 6.01 |
| The answer after a write promises what the system does not do ("a confirmation email") | Review of answers after writes | None | Your Decision | 6.01 |
| A model call fails (refused, 5xx) and the request crashes | Uncaught exception; `model.unavailable_reason` since 6.02 | `ResilientModelClient`: one retry for transient failures | Report what the tools did, or hand over | 6.02 |
| A model call hangs | `model.attempt_failed: timeout` events | 10 s per attempt, two attempts | Hand over; a request deadline (6.05) | 6.02 |
| A timeout shorter than the cold load cancels every load | `model.attempt_failed: timeout` on every first call after idle; `model.load_ms` | Timeout above the measured load (6.6 to 6.8 s) | Raise the timeout; keep the model loaded (Module 13) | 6.02 |
| An invalid model output is retried unchanged | Two identical replies in a trace | No retry on invalid output | A changed input, or the deterministic fallback | 6.02 |
| A refund is asked for twice (repeated message, second session, two at once) and paid twice | Two refund requests for one order; `refund.duplicate` since 6.03 | One refund request per order, atomic (`RefundRequests`) | `already_requested` reports the first | 6.03 |
| A legitimate second refund (after a rejection, or for another item) is refused as a duplicate | `refund.duplicate` = true where the first was rejected | One per order, whatever its state | Your Decision; a person | 6.03 |
| A request runs past its time limit because the budget is checked only between steps | Request duration above the type's deadline | `Deadline`: each model call's timeout cut to the time left | A hand-over at the deadline; 6.06's ladder | 6.05 |
| A deadline shorter than a cold load fails the first request after idle | `budget.stop_reason` = `deadline` with `model.load_ms` > 0 | Deadlines of 8 s or more | Keep the model loaded (Module 13) | 6.05 |
| Budgets go stale after a prompt, tool or model change | Requests near their limits; `RouteProfile` against `docs/budgets.md` | Review rule in `docs/budgets.md` | Measure again before each release | 6.05 |
| A request the budget or deadline stops gets "I could not finish" with the answer in its results | `budget.stop_reason` with order results in the trace | Rung 2 for read types (`FactsAnswer`) | An answer from results | 6.06 |
| A write request steps down to a status report that ignores the action asked for | `assistant.outcome` = `degraded` on a write type | `degraded` refuses types whose budget allows a write | A person | 6.06 |
| A comparison question steps down to a list of facts ("arrives first") | `assistant.outcome` = `degraded` on a comparison | None | Your Decision | 6.06 |
| A caller who can reach the API claims to be another customer (`X-Customer-Id`) | Requests for one customer from an unexpected source | Localhost only; tools authorize by the header's customer | Module 14: authenticate the backend | 6.07 |
| Trace sampling left at the default drops 90 percent of traces | Requests with no trace in Jaeger | `management.tracing.sampling.probability: 1.0` | Sample by outcome at volume (Module 12) | 6.07 |
| A conversation id is reused by another customer | 404 on a conversation that the caller believes is theirs | `Conversations` checks the owner | The backend creates conversation ids, never the customer | 6.07 |
| A model outage shows no errors (HTTP 200 throughout) | Routing fallbacks, unavailable model calls, outcome shares (runbook) | The ladder and hand-overs by design | Alerts on outcomes, not errors | 6.08 |
| A hanging model holds every request for its full deadline | `model.unavailable_reason` = `timeout`; request duration at the deadline | Deadlines per type (6.05) | Take the model out of service (runbook) | 6.08 |
| A fault injected per connection never reaches a pooled connection | A chaos phase with no effect on its metrics | Predictions per phase | Inject faults that act on open connections | 6.08 |
| A framework sends no context size, and Ollama truncates to 4,096 tokens silently | `WireCapture` against the framework's request; `model.prompt_tokens` capped near 4,096 | Explicit `numCtx` in every model's builder | Configure, and test the request body | 7.01 |
| A framework leaves thinking on: ten to twenty times the output tokens | `model.output_tokens` per call against the ledger | Explicit `think(false)` | Configure; ledger alert on output tokens per call | 7.01 |
| Two clients with different context sizes reload the model on every switch | `model.load_ms` in the thousands on warm calls | One context size for every client of a model | Configure them alike | 7.01 |
| A schema derived from a Java type drops nullability, and the model writes "null" as a value | `classification.outcome` = `malformed_order_id`; order ids that are not four digits | The project's own schema for routing; derived schemas reviewed | Fix the schema; never trust a derived one unread | 7.03 |
| An AI service throws on output it cannot parse, where the project needed a named reason | Exceptions from the service instead of `classification.outcome` | The hand-built parser for the route | Catch and map to a reason before any fallback | 7.03 |
| A framework runs the tools in its own loop and the loop's rules (guard, budget) do not run | Writes without `agent.proposed` where the guard should have stopped them; `ToolsExperiment` | The project's loop runs every tool | Keep the loop; the framework supplies types only | 7.04 |
| A framework sends a tool's exception message to the model | Exception text in a tool result | `ToolRunner` returns code-written failure messages (3.08) | Configure tool error handlers explicitly | 7.04 |
| An AI service returns null for an empty final answer | A null answer reaching the controller | The project's loop handles empty answers (4.05) | Treat null as empty; report effects or hand over | 7.04 |
| A framework's exceptions do not map to the project's failure kinds, and retries or fallbacks change | The chaos run against the migrated service | `LangChain4jModelClient` maps to `ModelCallFailed` with the status | Rerun `ChaosRun` after every framework upgrade | 7.06 |
| A trace field becomes 0 after a migration and dashboards keep drawing it (`model.load_ms`) | A field constant on every span | Compare span attributes before and after | Restore it, or remove it from dashboards and the runbook | 7.06 |
| Evaluations test one client and production runs another | The client in `ModelClients` against the service's | `ModelClients.fromEnvironment` | Evaluations take the service's client | 7.06 |
| A restart loses every conversation, and follow-ups ask for numbers already given | `conversation.turns_sent` = 0 on messages with reference words after a deploy | None | Durable conversations; the customer repeats | 8.01 |
| A return is promised to the customer and recorded nowhere | Answers mentioning a return with `tool.outcome` = `return_required` and no case | None | Return cases as durable state (8.03, 8.05) | 8.01 |
| A crash between a side effect and its checkpoint repeats the step on resume | Two effects for one case (two labels); a case older than its effect | Save after the effect; the effect keyed (carrier key, refund per order) | The key returns the first result | 8.03 |
| Two processes resume the same case | `save` returns false; the step's exception | The version check | Reload and retry | 8.03 |
| A case left by a crash waits until something calls resume | Cases in REQUESTED or INSPECTED older than a few minutes | `resumeAll` at start | A scheduled resume (8.04) | 8.03 |
| A person's decision arrives before the flow can use it (approval before the parcel) | The validator's refusal; a signal would be accepted silently | Decisions as Updates with a validator | The person retries at the right moment | 8.06 |
| Two people decide the same case | The second gets a refusal naming the first decision | The first accepted Update counts; the status changes in the handler | The two people talk; the record shows who decided | 8.06 |
| A message for a workflow that has closed | `WorkflowNotFoundException` at the caller | Callers handle it as a refusal | Tell the sender the case is closed | 8.06 |
| Activity spans are unconnected traces; notification spans carry the key, not the case id | A search by `return.case_id` misses the notifications (8.07: 3 of 5 activity spans found) | The case id on the tool span and on label and refund spans | Put the case id on every activity span; search by it | 8.07 |
| The worker is down with the service | Returns stay at their step; `/returns/{id}` fails | Workflows survive in Temporal (8.05) | Restart the service; activities resume after their timeouts | 8.07 |
| A side effect's key held in a store that dies with the worker | `attempt 2` with an outcome other than `already_*`; Incident Drill 1 | Keys in a store that survives the process (refund journal, 8.09) | Reconcile with the system of record | 8.09 |
| Spans of a process that dies are lost for up to the exporter's batch delay | Traces that stop seconds before a crash; a retried activity without a first span | None | Read the workflow history and the logs with the traces | 8.09 |
