# Postmortem: The Primary Provider Hangs for Five Minutes Under Load

Date: 2026-10-28 (Incident Drill 2, 13.07) · Release r13.07 · Trace ids: 30d1916b1dd463c8188371efa3a6d43c, b2b1212defd08e020e0a87fa842266cd, 25f4927bb64f5652d18d82e5be537811 (requests that waited for the primary)

## What happened

At 12 messages a minute, the primary model provider stopped answering for five minutes. The circuit breaker and the fallback provider (ADR 0017) kept every message answered, but 92 % of them sent the customer to a person, model calls failed on 50 %, and customers waited a median of up to 17.4 s and at worst 50.6 s, over retries. The page fired one minute after the provider had recovered.

## Timeline (from traces, metrics and alerts, UTC)

* 20:31:59 steady load starts; median answer 2.6–3.2 s (SteadyLoad, minutes 1–5).
* 20:37:00 first model call waits for the primary and falls back (`model.fallback_reason=timeout`); the breaker opens on the third (span events `model.circuit_opened`).
* 20:37–20:42 every 30 s, when the cool-down ends, the requests in flight try the primary again: 14 calls each wait the 12 s of a request's deadline (trace 30d1916b…: `classification` 11,996 ms, two `timeout` attempts, `circuit_opened`; the request stopped). Admission refuses 75 attempts with 503 (`assistant_admission_refused_total`); callers retry.
* 20:38:08 `AssistantHandOversBurn` pending (a ticket; it did not fire during the drill); 20:38:39 `AssistantRoutingFallbackSlowBurn` pending; 20:41:13 `AssistantRoutingFallbackFastBurn` pending.
* 20:42:13 last fallback call; 20:42:14 the primary answers again (`model.provider=primary`).
* 20:43:21 `AssistantRoutingFallbackFastBurn` fires: a page, a minute after the outage; resolved 20:44:51. No latency alert at any point.

## Root cause (operational)

The provider did not execute: an operational failure outside the assistant. What turned it into minutes of slow, handed-over answers was ours: after each cool-down the breaker let every concurrent request try the primary, and a trial call kept the primary's two attempts, so each trial held an admission slot for a request's whole deadline and stopped that request. The fallback, slower than the primary's budgets (13.03), answered few reads in time; writes were handed over by design.

## What we changed (code or configuration)

* `FallbackModelClient`: after the cool-down, one call at a time tries the primary; the others go to the fallback (`model.fallback_reason=circuit_trial`). Drill again: 9 calls waited for the primary instead of 14, refusals 35 instead of 75, the slowest answer in the outage 23.5 s instead of 50.6 s, requests answered by a model 11 instead of 7.
* Follow-up, not done: a trial call with one short attempt instead of the primary's two; it would stop costing one customer per cool-down.
* Follow-up, not done: alerts on the fallback answering and on admission refusals; the latency SLO measures one attempt on the server and never saw the customers' waits.

## Added to the eval set or runbook

Runbook, "Provider Outage Under Load". Failure register: the half-open breaker and the SLO blind to retries. `drills/provider-outage.sh` is run before every change to the model client, the breaker or admission.
