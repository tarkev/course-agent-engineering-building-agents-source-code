# Tool Contracts

Reviewed 2026-10-24 against ADR 0003. Every tool runs with the session's customer id; no tool takes one.

## get_order_status(orderId)

* Purpose: the status and expected delivery date of one of the customer's orders.
* Use when the customer names an order number; otherwise `list_orders`.
* orderId: string, supplied by the model; code requires four digits.
* Preconditions (code): order exists and belongs to the customer; otherwise outcome `not_found`
  (the same reply for both, 1.01).
* Effect: none. Idempotent.
* Result: order id, status, expected delivery date. Outcomes: `found`, `not_found`, `invalid_arguments`.
* Offered for: ORDER_STATUS, DELIVERY_PROBLEM, CANCELLATION, REFUND.
* Trace: `tool.name`, `tool.arguments`, `tool.outcome`.

## list_orders()

* Purpose: the customer's own orders, newest first, with status and expected delivery.
* Use when the customer asks about orders without a number, or about open orders.
* Parameters: none.
* Limits (code): at most 10 orders, plus the number not shown.
* Effect: none. Idempotent.
* Result: up to 10 orders and a count of the rest. Outcomes: `found`, `none`.
* Offered for: ORDER_STATUS, DELIVERY_PROBLEM, CANCELLATION, REFUND.
* Trace: `tool.name`, `tool.outcome`, `tool.results_returned`, `tool.results_truncated`.

## cancel_order(orderId)

* Purpose: cancel one of the customer's orders that has not shipped yet.
* Use only when the customer asks to cancel a specific order.
* orderId: string, supplied by the model; code requires four digits.
* Preconditions (code): order exists and belongs to the customer; status is PROCESSING.
* Effect: status becomes CANCELLED. Irreversible for the customer. Idempotent per request (3.08).
* Result: outcomes `cancelled`, `already_cancelled`, `not_cancellable` (with the current status),
  `not_found`, `invalid_arguments`.
* Offered for: CANCELLATION only.
* Trace: `tool.name`, `tool.arguments`, `tool.outcome`, `order.status_before`.

## request_refund(orderId, reason)

* Purpose: ask for a refund of one of the customer's orders.
* Use when the customer asks for money back for a specific order.
* orderId: string, supplied by the model; code requires four digits.
* reason: string, supplied by the model, at most 300 characters; shown to the reviewer, decides nothing.
* Amount: computed by code from the order total. Never an argument.
* Preconditions (code): order exists and belongs to the customer; status is DELIVERED.
* Decision (code): auto-approved if delivered within 30 days and total at most 100 EUR; otherwise a
  request for a person to review.
* Effect: creates a refund request. Idempotent per request (3.08).
* Result: outcomes `approved`, `queued_for_review`, `not_refundable` (with the reason), `not_found`,
  `invalid_arguments`; the amount as computed by code.
* Offered for: REFUND, DELIVERY_PROBLEM.
* Trace: `tool.name`, `tool.arguments`, `tool.outcome`, `refund.amount_cents`.
* problem (from 4.07): one of `damaged_or_wrong`, `not_arrived`, `wrong_charge`, `sending_back`, supplied by the model and recorded as `refund.problem`. `sending_back` creates no refund request: the outcome is `return_required`, and a person handles the return (ADR 0005).

## Changes

* 5.01: `list_orders` marks the open order with the earliest expected delivery `arrivesNext` (code computes it; the model compared the dates wrongly in every run).
* 6.01: `request_refund` with a `problem` that pays out (`damaged_or_wrong`, `not_arrived`, `wrong_charge`) runs only if the customer's message states that kind of problem (`WriteGuard`); otherwise code asks what went wrong. `sending_back` needs no evidence.
* 6.03: `request_refund` creates at most one refund request per order (`RefundRequests.addIfFirst`, atomic). A second request for the same order, from any request or session, returns `already_requested` with the first request's state and pays nothing; the span records `refund.duplicate`.
* 9.01: `get_order_status` and `list_orders` return an order's refund request (`refundRequest`: `state` approved or waiting_for_review, `amount`); their descriptions and `request_refund`'s say that a refund asked for earlier is checked with `get_order_status`.
* 9.07: `list_orders` returns each order's `items` as the customer would name them, and its description says to use it when the customer names an item instead of an order.

## search_policy(question)

* Purpose: the policy sections nearest to a question about a rule; never for the state of an order.
* question: string from the model, at most 300 characters. Effect: none; the same text for every customer.
* Result: `found` and the three nearest sections with their ids. Offered for: every route, fallback routes included.
* Trace: `tool.name`, `tool.arguments`, `policy.sections`; `retrieval.search` and `embedding.call` inside.
* 10.04: `request_refund` with `sending_back` runs only when the customer's message states they want to return and is not a question (`WriteGuard`); otherwise the guard proposes it. An order delivered more than 30 days ago gets `outside_return_window` (`RefundPolicy.RETURN_DAYS`, from `policies/returns.md`).
* 16.01: `get_order_status` returns a delivered order's `return` (`state`, `meaning`, both written by code) from the return flow, read within 1 s; `unknown` when Temporal does not answer, `none` when no return was opened.
