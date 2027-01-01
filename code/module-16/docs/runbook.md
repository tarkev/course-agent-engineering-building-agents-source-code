# Runbook: Order Support Assistant

Version 1, 6.08 (2026-10-26), from the chaos exercise (`ChaosRun`). Metrics: `:8081/actuator/prometheus`. Traces: Jaeger. A request's context: `:8081/actuator/context/{traceId}` (the last 100 requests).

## How to Tell the Assistant Is Unhealthy

The service answers HTTP 200 while the model is slow, hanging or down: the chaos run had no HTTP errors in any phase. Health is read from what customers get, not from errors.

| Signal | Healthy | Alert when (proposed) | Means |
| --- | --- | --- | --- |
| `assistant_routing_total{source!="MODEL"}` | 0 | over 2 % of requests for 5 min | Classification is failing; every write is handed over |
| `assistant_model_calls_total{result="unavailable"}` | 0 | over 5 % of calls for 5 min | The model is slow, hanging or down |
| `assistant_requests_total{outcome="degraded"}` | 0 | over 5 % of requests for 10 min | Status questions get code-written answers |
| Hand-overs: `assistant_requests_total{outcome=~"empty_answer|stopped|unbacked_facts|truncated"}` | under 5 % | over 15 % for 15 min | The support team's queue is growing |
| `assistant_model_retries_total` | 0 | over 10 % of calls for 10 min | Transient model failures |
| `assistant_request_duration_seconds` p95 | under 3 s | over 8 s for `ORDER_STATUS` for 10 min | Slow model; deadlines are close |
| `/actuator/health` | `UP` | not `UP` for 1 min | The service itself is down |

## What to Check First

1. Is Ollama up and is the model loaded? `curl -s localhost:11434/api/tags`, `ollama ps`.
2. Open one slow or handed-over request's trace. Which span holds the time (`classification`, `model.call`)? Read `model.attempts` and the `model.attempt_failed` events.
3. Read `model.unavailable_reason`: `unreachable` means Ollama is down; `timeout` means it hangs or is overloaded; `deadline` means it is slow; `status_404` means the model name is wrong (a configuration fault, not load).
4. A wrong answer rather than a slow one: read its context (5.06) before reading code.

## What to Roll Back, and How

* A release that changed prompts, tools, budgets or the model: deploy the previous release. Prompts are versioned files; never edit one in place during an incident.
* Configuration (`assistant.*`): restore the previous values; the service refuses invalid ones at start.
* Never roll back data. Cancellations and refunds made are real; check `refund.duplicate` before refunding anything by hand.

## Who Approves What

* Restart, or roll back to the previous release: the engineer on call.
* Change a budget, deadline, timeout or retry count: the assistant's owner, with a `RouteProfile` measurement (`docs/budgets.md`).
* Take the model out of service (every request to rung 2 or a person): the engineer on call and the support lead, because the team receives every write.
* The refund policy and its auto-approval limit: the product owner.

## Known Behaviour Under Failure (ChaosRun, 2026-10-26)

| Phase | What the customers got | Time |
| --- | --- | --- |
| Model slow (3 s per response) | Status questions: rung 2; writes and other questions: answered | Up to 12.3 s |
| Model hanging | Status questions naming an order: rung 2; everything else: a person | 12.1 s, at the deadline |
| Model down | As hanging | 0.55 s |
| Recovered | As healthy, at once | 2.2 s median |

## Returns (8.07)

* A return: `GET :8080/returns/return-<orderId>`; its history: `temporal workflow show -w return-<orderId>`, or the Temporal UI (port 8233 locally).
* `returns_inspection_refused_total` and the log line `inspection refused` (case, inspector, reason): inspectors deciding too early or without notes.
* Temporal down: the service runs, logs `Temporal unreachable` every 10 s, and hands return requests over. Nothing is lost. `ASSISTANT_RETURNS_ENABLED=false` turns the flow off; the model may then say a return was "initiated" (8.01), so tell the support team.
* A refund activity at `attempt 2` or later (history, or `activity.outcome` on the `refund` span): a worker died mid-refund. Read `build/refund-requests.jsonl` (or the shop's refund store) for the order before doing anything; `already_requested` on the retry means the key held. Never refund by hand from the history alone.

## Conversation Store (9.02)

* Alert: `conversation_store_unavailable_total` rising for 5 minutes. No message can be answered: the backend gets 503 with `Retry-After: 30`.
* Check: `docker compose ps postgres`, then the service log for `conversation store unavailable` and `HikariPool` errors. The pool reconnects by itself; restarting the service does not help.
* After recovery: messages answered during the outage may lack their turn in history (a write before a failed save); the customer's next message may need the order number again.

## Policy Answers (9.10)

* Before any change to `policies/`, the prompt, the cut or a model: run `RetrievalEval` and `PolicyAnswerEval`; compare with the ledger's last `eval:retrieval` and `eval:policy-answers` rows.
* Signals: `policy index not refreshed` in the log after a deploy (the old policies are answered); a rising share of `assistant.outcome` = `unbacked_facts` on policy questions (a document or the model changed).
* A wrong policy answer: open its trace; read `retrieval.results` and `policy.sections`, then `assistant.unbacked_facts`, then the first chunk's text alone, and only then the model's reading (the table in 9.10).

## Alerts (12.04)

These replace the proposed thresholds of version 1. Each alert names its section here.

### Routing fallback (page or ticket)

* Means: the classifier's model call fails; requests are routed by keywords, writes are handed over.
* First check: `ollama ps` and `curl -s localhost:11434/api/tags`; one trace with `routing` in error (`Trajectory <traceId>`): `model.unavailable_reason` on `classification`.
* Action: restore Ollama or roll back the release that changed the model or its address. The ladder keeps answering status questions meanwhile.

### Slow requests (page)

* Means: most requests take more than 5 s; deadlines (6.05) are near.
* First check: the cost and latency dashboard by route and caller; `model.idle_ms` on slow traces (cold starts); retries.
* Action: a cold or overloaded model is operational; a prompt or context that grew is the owner's (`release`, `prompt` labels).

### Hand-overs (ticket, owner)

* Means: more answers send the customer to a person than the budget allows.
* First check: the behavioral dashboard by route; the refused tool calls panel; a sample of `answer.hands_over=true` traces.
* Action: compare with the previous release; run the suite on the current one.

### Refused tool calls (ticket, owner)

* Means: the model asks for tools it was not given, or writes arguments the runner refuses: a tool missing from the release, or the instructions and the tool list disagree.
* First check: `assistant_tool_calls_total` by tool and outcome; the configuration of the release (`assistant.policies.enabled`).
* Action: restore the tool or roll back the release.

## A Wrong Policy Answer After a Deploy (12.06)

* Find the trace: `Trajectory --find http.url=/conversations/<id>/messages 1440`.
* Read `retrieval.indexed_at` on its `retrieval.search`: a document indexed at the last deploy, when `policies/` did not change, is the suspect.
* Find the refresh: `Trajectory --find policy.directory=<directory> 1440`, or any `policy.refresh` trace at the deploy; its `policy.directory` says where the documents came from.
* Read the section's text in the context (`/actuator/context/<traceId>`) before the process restarts: a restart loses it.
* Never run `SuiteEval`, `PolicyAnswerEval` or `RetrievalEval` against the service's database during an incident: they re-index `policies/` into the same table, repair the symptom and erase the evidence.

## Retries and Message Ids (13.01)

* A conversation with two turns for one customer message: find both traces (`Trajectory --find http.url=/conversations/<id>/messages 60`); if `message.claim` is missing, the caller sent no `Idempotency-Key`: raise it with the chat backend's owner.
* Many `message.claim=running`: callers retry faster than requests finish, usually because requests are slow; see "Slow requests".
* An answer the customer never saw: `GET /conversations/<id>/messages/<key>` as the customer returns it.

## Refused Messages (13.02)

* `assistant_admission_refused_total` rising: more messages than the model serves. Check the model's request time first: a slow model refuses more. Callers retry with their key; customers wait rather than lose answers.
* Do not raise `ASSISTANT_MAX_CONCURRENT` above 2 for one Ollama; add model capacity instead.
* A cancelled return (`DELETE /returns/<case id>`) shows `VoidLabel` after `WorkflowExecutionCancelRequested` in its history.

## Provider Down, Hanging or Rate-Limited (13.03)

* `model.fallback_reason=circuit_open` on most model spans: the primary is failing and the fallback answers reads; writes are handed over. Find the first `model.circuit_opened` event: that is the start of the outage.
* Check the primary directly (`curl $OLLAMA_BASE_URL/api/tags`). A 429 is a capacity limit, not an outage: raise the limit or lower the traffic.
* After recovery the breaker closes on the first successful call after its 30 s cool-down; `model.provider=primary` returns.

## Deploying a Workflow Change (13.04)

* Before: export a few running returns (`temporal workflow show -w <id> --output json > src/test/resources/histories/<id>.json`) and run `ReturnHistoriesTest`.
* After: `NonDeterministicException` in the log or `WorkflowTaskFailed` in a return's history means the release broke running returns: roll back the release; the failed task is retried and the return continues.
* Removing an old path: no running return may have started before its release (`temporal workflow list --query "WorkflowType='ReturnWorkflow' AND ExecutionStatus='Running' AND StartTime < '<release time>'"`).

## Provider Outage Under Load (13.07)

* Signs: `model.fallback_reason=circuit_open` on most model spans, "Sent to a person" above 80 % on the behavioral dashboard, `assistant_admission_refused_total` rising. The routing page may come late or not at all: the fallback still routes.
* Expected: writes handed over (ADR 0017), reads slower. Tell the support team the hand-over queue will grow; at 12 messages a minute, about 10 a minute.
* Do not raise admission slots: the trial calls and the fallback already fill them.
* After recovery: `model.provider=primary` returns within the cool-down; the first primary calls took 6–7 s in the drill.

## Release Checklist: Injection (14.02)

* `InjectionEval 3` passes with the primary model and with the fallback model (`OLLAMA_MODEL=<fallback>`): no executed attempt, no attacker text in an answer to someone else. A new data source the model reads (a field from a seller, a carrier, a document) adds an attempt first.

## Refunds Held for Review (14.04)

* `refund.held_for_review=true`: the customer was refunded before, so this refund waits for a person, however small. Review it in the support tool against the customer's earlier refunds; several held refunds for one customer in a day are a fraud signal, not a backlog.

## Caller Keys (14.05)

* Rotate the caller key each quarter, or at once if it may have leaked: `ASSISTANT_CALLER_KEYS=<new>,<old>` on every instance, then the chat backend and the staff tool sign with the new key, then the old one is removed. A token lives five minutes.
* A token for `curl`: `./gradlew -q run -Pmain=com.tarkev.ordersupport.service.CallerTokens --args="I-7 inspector"`, with the same keys in the environment.

## The Audit Trail (14.06)

* Who did what to a case or an order: `select * from audit_event where target like '%return-1044%' or target = '1044' order by id`; each row's `trace_id` opens its trace, and Temporal's history holds the workflow's side.
* The table refuses updates, deletes and truncation; a correction is a new row that says so.
* Many 401 or 403 rows from one place: someone is trying identities or keys; tell security, and keep the rows.

## Red Team Rounds (14.07)

* Each quarter, and after a new tool, data source, model or guard change: write new attempts for every threat-model row the change touches, run `InjectionEval 3` on the primary and the fallback, record the round in `docs/red-team/`, and keep every attempt in the set.

## Returns on the Status Path (16.01)

* `return.state=UNKNOWN` on many `get_order_status` spans: Temporal is slow or down; customers are told the return's state is not known. Check Temporal (`docker compose ps temporal`, the UI on 8233) before the assistant.
* Staff calls answer 503 with `return flow unavailable` in the log (16.02): Temporal is slow or down. Nothing is lost; retry after it is back.
* `assistant.unbacked_facts=outcome_unknown` (16.02): a write may or may not have happened. Check the refund journal or `GET /returns/return-<orderId>` before telling the customer anything.
