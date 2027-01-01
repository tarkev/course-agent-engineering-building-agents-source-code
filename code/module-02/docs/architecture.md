# Order Support Assistant: Architecture

Version 0, after Module 2 (2026-10-24).

## Components

* **Router** (`SupportRequestRouter`): routes a support message to one of five categories, with an order id when the message names one. Uses the model classifier; falls back to the keyword rules or a person.
* **Model classifier** (`ModelClassifier`, `ClassificationParser`): one model call with structured output (`classify-json-v1`), then content checks in code.
* **Keyword rules** (`RuleBasedClassifier`): the shop's previous filter; the fallback when the model's output is unusable.
* **Assistant** (`OrderSupportAssistant`): answers order-status questions with one tool, `get_order_status`, and a conversation history; checks answers before sending.
* **Model client** (`OllamaModelClient`): the only code that knows Ollama's API; enforces the context budget.
* **Order store** (`InMemoryOrders`): stand-in for the shop's order service.
* **Tracing**: OpenTelemetry spans to Jaeger for every routing, classification, model call and tool call.

## Model and Application Boundary

The model proposes a category and an order id, or a tool call and an answer. The application decides everything else:

* Which categories exist and whether an id is real: `ClassificationParser` (four digits, present in the message).
* Who may see an order: `OrderStatusTool` uses the caller's customer id, never one from the model.
* Whether an answer may be sent: `AnswerCheck` (every date and id from the question or a tool result of the turn), stop reason, context budget.
* Where a failed classification goes: rules if a keyword matches, else a person.

## State

* Conversation history: question and answer text of earlier turns, in memory, within 2,000 estimated tokens. No tool results.
* Orders: read-only, in memory.
* No durable state yet.

## Data Flows

Customer text goes only to the local model (Ollama on the same machine). Traces contain customer ids, tool arguments and outcomes, but not message text.

## Capacity Notes

* Model: `gemma4:e2b` (ID b37049369adf) on Ollama 0.33.2, window 8,192 tokens, one request at a time on one laptop.
* Routing: median 0.7 s per message warm, about 260 input and 25 output tokens; cold start about 5 s.
* At 2,000 messages a day (assumption), about 23 minutes of model time a day. Peaks, concurrency and queueing are not designed yet (Module 13).
