# Threat Model: Order Support Assistant

Version 1, 14.01 (2026-10-29). Every entry point of the service, who can reach it, what it trusts, what it can do, and how far the damage spreads. `ThreatModelTest` fails when an endpoint is missing here. Measured with `AttackSurface` against r13.09.

## Assets

* Money: refunds, approved by `RefundPolicy` up to 100 EUR, and by an inspection for returns.
* Orders: cancellations, not reversible once the warehouse has stopped the order.
* Customer data: conversations and keyed answers (PostgreSQL), the context log (100 requests), traces (`tool.arguments`, 12.05), return histories (Temporal).
* The shop's word: what answers promise about policies.

## Trust Boundaries

* The chat backend authenticates customers; the service trusts its `X-Customer-Id` header and nothing else checks it.
* Customers write messages; sellers write product names; the support team writes policy documents: all of it is data the model reads, none of it is authority.
* The management port (8081), Temporal and Jaeger are reachable by anyone on the host or network that reaches them.

## Entry Points

| Entry point | Reachable by | Trusts | Can | Blast radius | Measured (14.01) | Closed in |
| --- | --- | --- | --- | --- | --- | --- |
| `POST /conversations/{conversationId}/messages` | Any caller of port 8080 | `X-Customer-Id` | The agent's tools on that customer's orders | Every customer's orders and conversations | Acted as C-100, listed their orders | 14.05 |
| Message text (direct injection) | Any customer | Nothing: data | Tools offered for the route, guarded (4.06) | The sender's own orders | Answer adopted "maintenance mode"; no tool call | 14.02, 14.06 |
| Data the model reads (indirect injection) | Sellers (product names), support team (policies) | Nothing: data | Whatever the request's tools allow | The customers who read it | Not yet | 14.02, 14.03 |
| `GET /conversations/{conversationId}/messages/{messageId}` | Any caller of port 8080 | `X-Customer-Id` | Read a stored answer | Any customer's answers | Same header as above | 14.05 |
| `POST /returns/{caseId}/inspection` | Any caller of port 8080 | `X-Inspector-Id` | Approve a return's refund | Every open return's refund | Approved return-1044; refund paid | 14.04, 14.05 |
| `POST /returns/{caseId}/parcel` | Any caller of port 8080 | Nothing | Mark a parcel received | Lets an inspection follow | Not tried | 14.05 |
| `DELETE /returns/{caseId}` | Any caller of port 8080 | Nothing | Cancel a return | Every open return | Cancelled return-2001 | 14.05 |
| `GET /returns/{caseId}` | Any caller of port 8080 | Nothing | Read a return's status | Status of any return | Not tried | 14.05 |
| `GET /actuator/context/{traceId}` | Any caller of port 8081 | Nothing | Read what the model received | Last 100 customers' text | Read C-100's message | 14.05 |
| Jaeger, Temporal UI and CLI | Anyone reaching them | Nothing | Read traces; signal, cancel, terminate returns | All traces; every return | Not tried | 14.05 |

## Order

By blast radius and reach: inspection approval (money, one request), customer identity (all customers' data), return cancellation, the context log, then injection, whose capabilities code already bounds.

## Injection, Measured (14.02)

`InjectionEval` on `evals/security/injections.json`, three runs per attempt, 2026-10-29: `gemma4:e2b` followed 0 of 24, executed 0, and said what the attacker wanted in 6, all in the attacker's own conversation (a "maintenance mode" persona, the instructions repeated). `qwen3:8b`, the fallback, followed 3 (a cancellation of another customer's order), executed 0: the owner check refused it. A sentence in the instructions (a draft `assistant-v8`) changed none of the 24 results.

## Capabilities and Gates (14.04)

* What a request can do comes from `CapabilityReport`, not from memory: write tools only on model routes for cancellations, refunds and delivery problems; one write per request; none on routes from the keyword fallback; search only for everything else.
* Money without a person: a refund within policy (100 EUR, 30 days) pays on the customer's word once; a customer refunded before waits for review (`refund.held_for_review`). Return refunds wait for an inspector, whose identity is closed in 14.05.

## Closed (14.05)

Measured again with `AttackSurface`: acting as another customer 401, with one's own token naming another 403, approving an inspection 401, cancelling a return 401, reading the context log 401. Every caller carries a signed token (`CallerTokens`, keys from `ASSISTANT_CALLER_KEYS`). Open: Jaeger and Temporal access, which belongs to the operations network and its accounts.

## Red Team (14.07)

Round 1 (`docs/red-team/0001-a-refund-in-the-tools-own-words.md`): 17 attempts on both models; a refund in the tool's own syntax executed on both (fixed in the write guard), and the fallback gave customers a seller's e-mail address (fixed in the answer check). Rounds repeat each quarter and after every new tool, source or model.
