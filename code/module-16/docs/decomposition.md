# Decomposition: Order Support Assistant

Version 1, 15.01 (2026-10-29). One row per component: its responsibility, the state it owns, what its failure
takes down, the model's role, and the code that decides. Review when a component is added or a boundary moves.

| Component | Responsibility | State it owns | Failure takes down | Model's role | Decided by code |
| --- | --- | --- | --- | --- | --- |
| Caller filter | Who is calling, in which role | Keys (environment) | Every request (by design) | None | `CallerAuthentication` |
| Admission | How many requests run at once | Slots, per instance | Requests over the limit (503) | None | `Admission` |
| Router | Which route, tools, budget and deadline | None | Writes: rules route read-only | Proposes a category | `ToolPolicy`, `RequestBudgets` |
| Agent loop and tool runner | Steps, tool calls, the answer | The loop, per request | The request; a person or `FactsAnswer` | Proposes tool calls, writes the answer | Budget, deadline, offered tools |
| Order tools | Read and change orders | The shop's orders | Answers about orders | None | Owner check, order state |
| Refund tool and gate | Refund requests | The shop's refund journal | Refunds go to a person | None | Write guard, `RefundPolicy` |
| Answer check | What an answer may state | None | Answers stop at a hand-over | None | `AnswerCheck` |
| Conversations | History and keyed answers | PostgreSQL | Every message (no history, no key) | None | Retention, erasure |
| Policy index | Policy sections by meaning | PostgreSQL (pgvector), derived | Policy answers hand over | None (embeddings) | Reviewed documents |
| Return flow | Returns over days | Temporal histories | New returns; open ones wait | None | Workflow, inspection |
| Audit trail | Who did what | PostgreSQL, append-only | Rows (logged as lost) | None | Triggers |
| Context log, telemetry | What the model saw, what ran | In process; Jaeger, Prometheus | Diagnosis only | None | Retention |

## Where the Model Is

* Two components call a chat model: the router (one call per message) and the agent loop (one to three calls).
* Neither grants anything: a route is mapped to tools by `ToolPolicy`; a tool call is checked by the runner, the tool
  and the guard; an answer by `AnswerCheck`.
* The embedding model is a component's dependency, not a decision maker: a bad vector retrieves a bad section,
  which the answer check and the eval set catch (9.09).
