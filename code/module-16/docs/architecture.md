# Order Support Assistant: Architecture

Version 2, after Module 4 (2026-10-24). Version 1 (after Module 3) had a one-round assistant.

## Components

* **Support desk** (`SupportDesk`): the entry point for one customer message. Routes it, picks the tools for the route, and hands it to the assistant.
* **Router** (`SupportRequestRouter`, `ModelClassifier`, `ClassificationParser`, `RuleBasedClassifier`): category and order id; keyword fallback, else a person.
* **Tool policy** (`ToolPolicy`): tools per category; a route from the fallback gets read tools only.
* **Assistant** (`OrderSupportAssistant`): instructions (`assistant-v4`), conversation history, the observe–decide–act loop, answer check.
* **Budget** (`ExecutionBudget`, `Budget`): per request at most 4 steps, 6 tool calls, 1 write, 4,000 prompt tokens and 20 seconds; no repeated call. A stop tells the customer what was done.
* **Write guard** (`WriteGuard`): a write runs only on an order the customer named; otherwise the request stops with a code-written proposal (`needs_confirmation`).
* **Tool runner** (`ToolRunner`): offered check, undeclared arguments recorded, 2-second timeout, one retry for reads, idempotency keys for writes, every call traced.
* **Tools**: `get_order_status`, `list_orders` (read); `cancel_order`, `request_refund` (write, with `problem`); contracts in `docs/tool-contracts.md`.
* **Stores**: `OrderStore` (in memory), `RefundRequests` (in memory), `IdempotencyRecord` (in memory, per process).
* **Model client** (`OllamaModelClient`): the only code that knows Ollama's API.

## Shapes (ADR 0005)

* Status and list questions: the loop with read tools only.
* Cancellations and refunds for damage, non-arrival or wrong charges: the bounded agent.
* Returns: a person (`return_required`); a workflow from Module 8.
* Anything else: a person.

## Model and Application Boundary

The model proposes a category, a next step, a tool, an order, a refund problem and a reason. Code decides:

* which tools a request can see (policy), and whether a named tool may run (runner);
* how many steps, calls, writes, tokens and seconds a request may use (budget);
* whether a write runs now or is proposed (write guard);
* whether arguments are well-formed (`ToolArguments`);
* whose order, which state, which amount, whether a refund is approved or is a return (tools, `RefundPolicy`);
* whether an answer may be sent (`AnswerCheck`, outcome, context budget).

## State

* Orders and refund requests: in memory, lost on restart.
* Idempotency keys: in memory, per process, no expiry.
* Conversation: text of earlier turns, within 2,000 estimated tokens.
* Loop state (messages, budget counters, results): per request, discarded when it ends.
* Proposals are not stored: a confirmation is a new request that names the order.

## Data Flows

Customer text goes to the local model only. Traces hold customer ids, tool arguments (refund reasons in the customer's words), decisions per step and outcomes, not message text.

## Capacity Notes

Measured with `DeskRun` (ledger, 2026-10-24): per customer request 2.9 model calls, 0.9 tool calls, about 1,260 input and 80 output tokens, median 2.5 s, slowest 3.0 s, on one laptop with one Ollama serving requests one at a time. The worst case is bounded: 1 routing call and 4 steps, so 5 model calls per request.

* At 2,000 requests a day (assumption): about 82 minutes of model time a day; about 0.31 USD per 1,000 requests at ADR 0002's reference price.
* At ten times the volume, with 10 percent of a day's requests in the peak hour: 2,000 requests in that hour need about 82 minutes of model time at the median, more if the mix shifts to multi-step requests. One Ollama cannot keep up (Module 13).
* The idempotency record is per process: a second instance would let each run the same key once.

## Context (after Module 5, 2026-10-26)

* **Context policy** (`docs/context-policy.md`): every part of the context, with the code that enforces it.
* **Redaction** in `SupportDesk`, before routing; **history** selected, digested and followed by a fresh lookup of the order in focus.
* **Context log** (`ContextLog`, `ContextView`): what every model call received, by trace id, in memory for the last 100 requests. With the conversation, the only place that keeps message text.

## The Service (after 6.07, 2026-10-26)

* Spring Boot 4.1 at the edges only: `AssistantProperties` (validated configuration), `AssistantConfiguration` (builds the plain-Java core), `ConversationController` (`POST /conversations/{id}/messages`), `ContextEndpoint` (`/actuator/context/{traceId}`) and health, on a management port.
* Identity: the customer id comes from the chat backend in `X-Customer-Id`; the service listens on localhost only until Module 14 authenticates the backend. Conversations belong to the customer who started them.
* Tracing: Spring's OpenTelemetry starter, sampling 1.0, OTLP to Jaeger; the core's span names are unchanged under the HTTP span.

## Model Access (after Module 7, 2026-10-26)

* `LangChain4jModelClient` behind `ModelClient` for every model call of the service (ADR 0010); `OllamaModelClient` for comparisons and the experiments of Modules 2 to 6. One context size (8,192) for both, so the model is never reloaded between them (7.01).
* LangChain4j owns HTTP, JSON and the message and tool types; the project owns the schemas, the loop, the tools, the memory and every check.

## State Model (after 8.01, 2026-10-27)

* System of record (the shop's, survives the assistant): orders, refund requests. Writes are keyed there: an order's status for cancellations, one refund request per order (6.03).
* Durable, the assistant's own: conversations (lost on restart today), return cases (none yet: 8.03 and 8.05 build them).
* Derived, rebuilt per request: a step's context, the selected history, computed fields such as `arrivesNext`.
* Ephemeral, one request: the loop's messages, the budget's counters, the runner's idempotency keys, the context log's window (5.06).

## Returns (ADR 0011, after 8.04)

* The return flow runs on Temporal from 8.05: the workflow holds the case's state in its event history; the carrier, the refund and the notifications are activities with keys; parcel and inspection arrive as Signals and Updates.
* The hand-built flow of 8.03 (`returns.ReturnFlow`, `CheckpointStore`) stays for comparison and is not wired into the service.
* Workflow `return-<orderId>` on task queue `returns` (8.05): the id is the key, so one open return per order. Activities: the label, the refund, the notifications, each with a key from the case id; start-to-close 10 s, retries from 1 s doubling to 5 min, no maximum.
* A crashed activity is retried after its start-to-close timeout (measured: about 10 s); the history records the retry as the attempt number and the previous failure on `ActivityTaskStarted`.
* Human in the loop (8.06): the parcel scan is a signal; the inspection is an Update `inspect(Inspection)` with a validator (parcel received, inspector named, a rejection with a note, first decision only). Accepted decisions are recorded with their arguments in the history; refused ones are not recorded.
* In the service (8.07): `request_refund` (`sending_back`) starts the return; the worker runs in the service, started in the background; `/returns/{id}/parcel`, `/returns/{id}/inspection`, `GET /returns/{id}`.
* Refund requests (8.09): a journal file (`assistant.refund-journal`), each request on disk before it is reported; the key survives a crash of the worker. The `drill-1` profile halts the process after a refund, for Incident Drill 1.

## Memory (after 9.01, 2026-10-27)

* Memory across conversations: none (ADR 0012). Each order's refund request is part of its record in `get_order_status` and `list_orders`, so a customer who comes back is answered from the record.

## History in PostgreSQL (after 9.02, 2026-10-27)

* `conversation` and `conversation_turn` (Flyway `V1`), read per request by `Conversations` (span `conversation.load`, `conversation.turns_loaded`) and appended after the answer: any instance continues any conversation, a restart loses none.
* PostgreSQL 17 with pgvector in `compose.yaml` (host port 25432); 2 s connection timeout; 503 with `Retry-After: 30` when it is unavailable.
* Tests use a Testcontainers database (`jdbc:tc:` URL), so they need Docker.

## Policy Index (after 9.06, 2026-10-27)

* `policies/*.md`: five documents (refunds, returns, shipping, delivery problems, cancellations), maintained by the support team.
* `policy_chunk` (Flyway `V2`, pgvector 0.8.1): one chunk per `##` section, its text headed by title and heading; `vector(768)` from `embeddinggemma`, the model and a content hash per document; exact cosine search, no vector index (ADR 0013).
* `PolicyIndex.refresh` at start, in the background (`PolicyConfiguration`, `assistant.policies.*`): re-embeds documents whose chunks or model changed, and `dropOthers` removes documents that are gone; a failure keeps the previous index. `search` traced as `retrieval.search` with `embedding.call`. Not yet used by the assistant (9.09).

## Kinds of Retrieval (after 9.07, 2026-10-27)

* An order number: a tool lookup by key, no retrieval.
* An item of the customer's: structured, the customer's orders with their items (`OrderStore.items`, in `list_orders`).
* A rule or a process: semantic search over the policy sections. Lexical and fused search were measured and not adopted (`RetrievalKindsExperiment`).

## Policy Retrieval in the Assistant (after 9.10, 2026-10-27)

* `search_policy` (read, every route; ADR 0014): the three nearest policy sections, through `PolicyIndex`; prompt `assistant-v6`.
* `AnswerCheck`: dates, order ids, and durations and amounts (business days, hours, weeks, EUR) must appear in the question or a tool result of the turn.
* Evaluations: `RetrievalEval` (chunk labels, recall, MRR, latency from spans) and `PolicyAnswerEval` (answers end to end), both writing ledger rows.

## Coordination Costs (after 10.02, 2026-10-27)

* One agent per request (10.01): 3.1 model calls per question on the architecture set; an orchestrator with two workers needed 4.5.
* One Ollama serves one request at a time: workers at once took as long as in turn (5.4 to 6.3 s for a two-part question). Parallel agents need model capacity first.
* Agents, if any, share state only through the system of record's keyed writes; there is no shared store for agents.
* A request is one trace: work a request starts on another thread is given the context (`Context.current().wrap`).

## Version 3 (after Module 10, 2026-10-27)

* Shape (ADR 0015): a router and one agent loop per request; no second agent. Measured against an orchestrator with two workers on `evals/architecture/questions.json` (10.01); any change of shape is measured there first.
* Boundaries in code: tool authorization (3.06), budgets and deadlines (6.05), the write guard for refunds that pay out (6.01) and for returns (stated wish, not a question; 10.04), the return window (`RefundPolicy.RETURN_DAYS`), `AnswerCheck` for dates, ids, durations and amounts (9.09).
* Failure boundaries around each dependency: tool timeouts and results, `ResilientModelClient`, the degradation ladder; measured with the embedding model and the chat model down (10.03).
* State: the shop's records (orders with items, refund requests), the assistant's own (conversations in PostgreSQL, returns in Temporal), derived (the policy index), ephemeral (loop, context log). Agents, if ever added, share state only through the records' keyed tools (10.02).

## Observability (after Module 12, 2026-10-28)

* Two dashboards from the spans (12.01): operational (did it run?) and behavioral (did it do the right thing?), plus cost and latency (12.03), in Grafana over Prometheus, provisioned from `ops/`.
* The trace model (`docs/trace-model.md`, 12.02): one trace per message, eleven span names, six rules, audited on stored traces (`Trajectory --audit`); the policy refresh has a trace of its own (12.06).
* Dimensions (12.03): route on every span; labels from fixed sets only; exemplars from histogram buckets to traces; `model.idle_ms` for cold starts.
* SLOs (`docs/slos.md`, 12.04): routed by the model 99 %, answered within 5 s 95 %, without a hand-over 85 %; burn-rate rules tested with `promtool`; refused tool calls as a zero-baseline ticket.
* Customer text: the context log only (ADR 0007); exported spans still carry `tool.arguments` (12.05, open).

## API Boundary (after 13.01, 2026-10-28)

* Synchronous messages with the route's deadline; the caller's message id (`Idempotency-Key`) keys each attempt in `message_request` (Flyway `V3`), so a retry never runs the assistant twice and an abandoned answer can be fetched. Contract: `docs/api.md`.
* Asynchronous: returns, on Temporal (8.07). No streaming: answers are checked whole (9.09).

## Backpressure and Cancellation (after 13.02, 2026-10-28)

* Admission: two messages run at once (`assistant.max-concurrent-requests`, measured against one Ollama); the rest wait up to 2 s in arrival order, then get 503 with `Retry-After`.
* Returns: Temporal's workers pull tasks only with a free slot; a backlog waits in the task queue. A cancelled return voids its label by key and tells the customer, in a detached cancellation scope; an approved refund runs in one too.

## Providers (after 13.03, 2026-10-28)

* Primary: Ollama with `gemma4:e2b`. Fallback (ADR 0017): a second endpoint and model (`OLLAMA_FALLBACK_*`), for routing and read-only requests, behind a circuit breaker (3 failures, 30 s); `model.provider` and `model.fallback_reason` on every model span.
* Rate limits (429) are not retried on the same provider; they count as failures toward the breaker.

## Versioning (after 13.04, 2026-10-28)

* Returns are versioned per change (`Workflow.getVersion`, ADR 0018); `ReturnHistoriesTest` replays histories exported from running returns before every release.
* Requests have no state between them: a prompt or tool change applies from the next request. In flight across a deploy: keyed messages (taken over after 24 s, 13.01) and running returns.

## Production (after Module 13, 2026-10-28)

* Keyed synchronous messages (`docs/api.md`), returns on Temporal; admission per instance; a fallback provider for reads behind a breaker with one trial per cool-down; versioned workflows (ADR 0018); capacity in `docs/capacity.md`; Incident Drill 2 in `drills/provider-outage.sh`.

## Threat Model (after 14.01, 2026-10-29)

* `docs/threat-model.md`: assets, trust boundaries and every entry point with its reach, trust, capability, blast radius and measured result; `ThreatModelTest` keeps it complete. Four of five probed paths succeeded without any credential (`operations.AttackSurface`).

## Injection (after 14.02, 2026-10-29)

* Marketplace orders: product names are written by sellers and reach the model through `list_orders`. Injection attempts are eval cases (`evals/security/injections.json`), run by `InjectionEval` as a release gate on both models; the boundary is code (route tools, write guard, owner checks), not the instructions.

## Capabilities (after 14.04, 2026-10-29)

* `operations.CapabilityReport` prints, from `ToolPolicy` and `RequestBudgets`, the tools and writes of every route and routing source. `RefundPolicy.limitedToOneAutomatic`: the customer's word pays out once; a customer refunded before waits for review.

## Callers and Secrets (after 14.05, 2026-10-29)

* Every call carries a signed token (HS256, five minutes; `CallerTokens`), checked by `CallerAuthentication` on both ports: a customer's token must name the `X-Customer-Id`, an inspector's the `X-Inspector-Id`; support for the rest of a return, operators for the context log; health and metrics open.
* Keys come from `ASSISTANT_CALLER_KEYS` (no default; the first signs, all verify), never from the repository or the logs.
* No model-written code runs, so there is no sandbox; a request is contained by its token's subject, its route's tools and the owner checks.

## Audit Trail (after 14.06, 2026-10-29)

* `audit_event` (Flyway `V4`), append-only by trigger, written by `AuditTrail` from ending spans: tool writes with the customer and the authenticated actor, staff calls, refusals. `RequestDimensions` copies `customer.id` and the caller to child spans.

## Security (after Module 14, 2026-10-29)

* Threat model with a test (14.01); injection attempts as a release gate on both models (14.02, 14.07); one automatic refund per customer (14.04); signed callers on both ports, keys from the environment (14.05); an append-only audit trail from spans (14.06); the write guard reads only the customer's own words, and answers name no contact detail but the shop's (14.07).

## Decomposition (after 15.01, 2026-10-29)

* `docs/decomposition.md`: twelve components, each with its state, failure domain, the model's role and the code that decides. Two call a chat model (router, agent loop); neither grants anything (ADR 0019).

## Models and Providers (after 15.03, 2026-10-29)

* One model for every route (ADR 0020); the read fallback on capacity independent of the primary's machine. `ModelProfile` gives pass, latency and cost per route for any model; numbers in `docs/budgets.md`.

## Capstone Scope (after 16.01, 2026-10-29)

* `docs/requirements.md`: what the assistant does, its invariants with their tests, the envelope, when the capstone is done. Returns are visible to customers through the order lookup (ADR 0021), read with a deadline set by the caller.

## Hardening (after 16.02, 2026-10-29)

* Every call to Temporal has a deadline set by its caller; an answer after an unknown write is a hand-over; the policy's numbers are tested as literals. Accepted risks are ranked in `docs/requirements.md`.
