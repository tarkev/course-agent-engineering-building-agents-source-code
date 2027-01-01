# Budgets per Request Type

Version 1, 6.05 (2026-10-26), part of the cost and latency ledger. Measured with `RouteProfile`; enforced by `RequestBudgets`, `Budget` and `Deadline`. Cost at ADR 0002's reference price, about 80 output tokens per request.

| Request type | Measured (avg prompt tokens, max ms) | Budget (steps, tool calls, writes, prompt tokens, deadline) | Cost per 1,000 |
| --- | --- | --- | --- |
| ORDER_STATUS | 1,186; 2,626 | 3, 4, 0, 2,500, 10 s | 0.30 USD |
| CANCELLATION | 1,330; 1,960 | 3, 4, 1, 3,000, 12 s | 0.33 USD |
| REFUND | 1,551; 2,576 | 3, 4, 1, 3,600, 12 s | 0.37 USD |
| DELIVERY_PROBLEM | 1,641; 2,755 (2 requests) | 3, 4, 1, 3,600, 12 s | 0.39 USD |
| OTHER | 460; 989 (2 requests) | 1, 0, 0, 1,000, 8 s | 0.13 USD |

Review after any change to prompts, tools or model, and when a type's requests reach a limit more than once in a hundred.

## When a Budget Runs Out (6.06)

* Read types (`ORDER_STATUS`): rung 2, an answer from the order results by code (`FactsAnswer`); if code cannot read an order the message names or the list, a person.
* Write types (`CANCELLATION`, `REFUND`, `DELIVERY_PROBLEM`): what the tools did, if anything; otherwise a person.
* `OTHER`: a person.

## Changes

* 9.09: `OTHER` 2 steps, 1 tool call, 0 writes, 2,000 prompt tokens, 8 s, for `search_policy` (measured: 2 steps, 1 call, about 1,000 tokens, 2.4 s). The budget of 6.05 (1 step, no tool calls) refused every policy search.

## Models per Route (15.03)

Measured with `ModelProfile` on the suite, 2026-10-29, reference price of ADR 0002. Cases per route are each model's own routing.
| Model | Pass | Median | Worst | Tokens in / out per message | USD per 1,000 | USD per 1,000 correct |
| --- | --- | --- | --- | --- | --- | --- |
| `gemma4:e2b` | 55 of 63 | 2.4 s | 10.0 s (cold) | 1,646 / 72 | 0.39 | 0.45 |
| `qwen3:8b` | 45 of 63 | 5.0 s | 12.4 s | 1,679 / 77 | 0.40 | 0.56 |
