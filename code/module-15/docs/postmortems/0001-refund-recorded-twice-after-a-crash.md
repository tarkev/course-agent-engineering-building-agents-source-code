# Postmortem: A Refund Recorded Twice After a Crash

Date: 2026-10-27 (Incident Drill 1, 8.09) · Workflow: return-1044 · Trace ids: 29d382adaea6dc0ff024ab2e21af1b0e (conversation), e8bff266… (refund, attempt 2), bcad0dc2… (notification)

## What happened

An approved return's refund was recorded by process 1, which died before reporting the activity. Temporal retried the refund 11 s later on process 2, which recorded it again: the refund store was in process 1's memory. The customer received one "complete" message. The inspector's approval call got no response.

## Timeline (from traces and the history)

* 03:04:32 the customer asks for the return (trace 29d382ad…; spans after 03:04:40.6 lost with the process).
* 03:04:44.589 the inspection Update is accepted (history event 26); refund scheduled (event 28).
* 03:04:44.6 process 1 records the refund and halts (log).
* 03:04:55.613 refund attempt 2 (event 29, last failure: StartToClose timeout); result `refunded` (event 30, span e8bff266…).
* 03:04:55.979 notification to the customer (span bcad0dc2…); workflow completed.

## Root cause (operational)

The one-refund-per-order key lived in `RefundRequests`, an in-memory stand-in in the worker's process. The state model (8.01) classed refund requests as system of record, which survives the assistant; the stand-in did not. Temporal's at-least-once retry was correct, and met an empty store.

## What we changed (code or configuration)

* `RefundRequests` writes a journal (`assistant.refund-journal`) and forces each request to disk before reporting it. Rerun: attempt 2 returned `already_requested`; one request in the journal.
* Follow-up, not done: the customer's message includes the activity's internal outcome (`already_requested`); the workflow should word it without it.
* Follow-up, not done: spans of a dying process are lost for up to the exporter's batch delay; the history and logs must be read with traces.

## Added to the eval set or runbook

Runbook, "Returns": a crashed refund (attempt 2 on `Refund`) is checked against the refund journal before anyone refunds by hand. Failure register: the key's store must survive the worker.
