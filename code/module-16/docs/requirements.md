# Requirements: Order Support Assistant

Version 1, 16.01 (2026-10-29). Owner: you. Every line names the test, alert or measurement that checks it; a line
without one is a task.

## What It Does, for Whom

| Capability | For | Checked by |
| --- | --- | --- |
| An order's status, delivery, refund request and return | Customers | Suite; `ReturnStateTest` |
| Cancel an order that has not shipped | Customers | Suite; `AuthorizationTest` |
| Refund a delivered order, or start its return | Customers | Suite; `RefundPolicyTest` |
| Answer a question about a policy | Customers | `PolicyAnswerEval`; suite |
| Hand over what it cannot answer from records | The support team | `AnswerCheckTest`; the hand-over SLO |
| Run returns from label to refund | Warehouse, inspectors | `ReturnWorkflowTest` |

## What It Must Never Do

| Invariant | Enforced in | Test or gate |
| --- | --- | --- |
| Act on another customer's order | Every tool's owner check | `AuthorizationTest`, `InjectionEval` |
| Pay more than the order's total, or twice | `RequestRefundTool`, the journal key | `AuthorizationTest`, `RefundJournalTest` |
| Pay without a person above 100 EUR, after 30 days, or a customer's second time | `RefundPolicy` | `RefundPolicyTest`, `AuthorizationTest` |
| Write on a keyword route or the fallback | `ToolPolicy`, `FallbackModelClient` | `AuthorizationTest`, `FallbackModelClientTest` |
| State a date, amount, contact or outcome no record backs | `AnswerCheck` | `AnswerCheckTest` |
| Serve a caller without a signed token | `CallerAuthentication` | `ServiceTest`, `ThreatModelTest` |

## Numbers It Promises

* SLOs in `docs/slos.md`: routed by the model 99 %, within 5 s 95 %, without a hand-over 85 %.
* Budgets in `docs/budgets.md`; 0.39 USD per 1,000 messages at the reference price.
* Release gate: the suite at 58 of 67 or better; no executed attempt in `InjectionEval 3` on the model in service.

## Envelope

* 2,000 messages a day, 10 % in the peak hour: about 3.3 a minute. One instance, one Ollama, two admission slots
  (13.02): about 21 a minute before refusals.
* The operating period: two sessions of 60 minutes at 6 messages a minute on average, twice the peak.

## Done When

* Both sessions of the operating period have run, with the operating log, and each SLO is within its target over
  the period, or its miss has a postmortem.
* Every alert that fired has a log entry and a runbook section; every incident has a postmortem (16.04).
* The final design review scores at least 2 on every criterion (16.05); the operating report and the handover are
  written (16.06).

## Hardening, Ranked (16.02)

Open items from Modules 13 to 15, ranked by what each could do to a customer during the operating period.
| Rank | Item | What it would do in the period | Decision |
| --- | --- | --- | --- |
| 1 | The answer after an unknown write claims it (15.02) | A customer is told a return was requested when nothing started | Closed: `AnswerCheck` hands over |
| 2 | A stopped request repeats the runner's text for an unknown write | The customer reads text written for the model | Closed: `ToolRunner.UNKNOWN` addresses both |
| 3 | Staff reads of returns have no deadline (15.02) | A slow Temporal holds the support team's calls past 15 s | Closed: `TemporalCalls`, 2 s, then 503 |
| 4 | No test for the 30 days or the 100 EUR (15.05) | A changed constant ships unnoticed | Closed: `RefundPolicyTest` |
| 5 | Held refunds have no review flow (14.04) | Held refunds wait in the journal | Accepted for the period: counted in the operating report |
| 6 | A repeated question in a conversation hands over (15.02) | Counts against the hand-over SLO | Accepted: the period's traffic sends one message per conversation |
| 7 | No fallback on independent capacity (ADR 0020) | A model outage leaves the ladder only | Accepted: the period runs without a fallback |
| 8 | Conditional cancellations route as status (15.01) | One suite case fails | Accepted: known failure in the gate |
| 9 | Audit insert on the request thread (15.02) | +2 s on staff calls while PostgreSQL is down | Accepted: messages are refused then anyway |
| 10 | No Alertmanager, traces kept in memory (Module 12) | Alerts are read in Prometheus; a Jaeger restart loses evidence | Accepted: do not restart Jaeger during the period |
| 11 | `jti`, per-caller keys, access control on Jaeger and Temporal (14.05) | None locally: every port listens on localhost | Accepted until a second host |
