# Order Support Assistant: Architecture

Version 1, after Module 3 (2026-10-24). Version 0 (after Module 2) described routing only.

## Components

* **Support desk** (`SupportDesk`): the entry point for one customer message. Routes it, picks the tools for the route, and hands it to the assistant.
* **Router** (`SupportRequestRouter`, `ModelClassifier`, `ClassificationParser`, `RuleBasedClassifier`): category and order id; keyword fallback, else a person.
* **Tool policy** (`ToolPolicy`): tools per category; a route from the fallback gets read tools only.
* **Assistant** (`OrderSupportAssistant`): instructions (`assistant-v4`), conversation history, one round of tool calls, answer check.
* **Tool runner** (`ToolRunner`): offered check, undeclared arguments recorded, 2-second timeout, one retry for reads, idempotency keys for writes, every call traced.
* **Tools**: `get_order_status`, `list_orders` (read); `cancel_order`, `request_refund` (write); contracts in `docs/tool-contracts.md`.
* **Stores**: `OrderStore` (in memory), `RefundRequests` (in memory), `IdempotencyRecord` (in memory, per process).
* **Model client** (`OllamaModelClient`): the only code that knows Ollama's API.

## Model and Application Boundary

The model proposes a category, a tool, an order and a reason. Code decides:

* which tools a request can see (policy), and whether a named tool may run (runner);
* whether arguments are well-formed (`ToolArguments`);
* whose order, which state, which amount, whether a refund is approved (tools, `RefundPolicy`);
* whether an answer may be sent (`AnswerCheck`, stop reason, context budget).

## State

* Orders and refund requests: in memory, lost on restart.
* Idempotency keys: in memory, per process, no expiry.
* Conversation: text of earlier turns, within 2,000 estimated tokens.

## Data Flows

Customer text goes to the local model only. Traces hold customer ids, tool arguments (including refund reasons in the customer's words) and outcomes, not message text.

## Capacity Notes

Measured with `DeskRun` (ledger, 2026-10-24): per customer request 2.8 model calls, 0.9 tool calls, about 1,150 input and 75 output tokens, median 2.2 s, slowest 3.2 s, on one laptop with one Ollama serving requests one at a time.

* At 2,000 requests a day (assumption): about 75 minutes of model time a day; about 0.29 USD per 1,000 requests at ADR 0002's reference price.
* At ten times the volume, with 10 percent of a day's requests in the peak hour: 2,000 requests in that hour need about 75 minutes of model time. One Ollama serving one request at a time cannot keep up, and the queue grows for the rest of the hour. This is the first limit the system will hit (Module 13).
* The idempotency record is per process: a second instance would let each run the same key once.
