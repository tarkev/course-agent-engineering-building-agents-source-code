# ADR 0003: The Tools the Model May Call

Status: accepted · Date: 2026-10-24

## Context

The router (ADR 0002) knows what a message is about. The support team asked for the assistant to act on
it: look up and list orders, cancel orders, issue refunds, change addresses, offer vouchers. Offered tool
definitions alone, with nothing executed, `gemma4:e2b` asked to cancel an order on an instruction added to
a status question, and passed a customer's "500 EUR" into a refund for an 89.90 EUR order (3.01).

## Options

1. Offer every capability the team listed as a tool.
2. Offer read tools, and side-effecting tools only in forms where code supplies every consequential value
   and checks every condition; keep the rest out.
3. Offer read tools only, for now.

## Decision

Option 2:

* `get_order_status(orderId)` and `list_orders()`: read-only, the caller's own orders only.
* `cancel_order(orderId)`: only the caller's own order, only while `PROCESSING`; offered only when the
  router classifies the message as a cancellation.
* `request_refund(orderId, reason)`: the amount is computed by code from the order; approved
  automatically only if delivered within 30 days and at most 100 EUR, otherwise queued for a person.
  Offered only for refund and delivery-problem messages.
* Kept out: refunds with a model-supplied amount, address changes, vouchers, any tool that takes a
  customer id.

## Consequences

* The model chooses which order and which operation; code decides whether, and supplies amounts.
* Each offered tool adds about 60 tokens to every call that offers it; tools are offered per route.
* Cancellation is irreversible and depends on the router's category and the order state; 3.06 adds the
  checks, 3.07 offers tools per route, 3.08 makes it
  idempotent.

## Rejected Alternative and Why

Option 1: measured, it let message text choose refund amounts. Option 3: safe, but cancellations and
refund requests are the two most common messages after status questions (1.01's sample: 7 of 20), and
both can be made safe enough with checks in code.
