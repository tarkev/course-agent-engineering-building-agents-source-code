# Diagnosis 0001: Last Month's Policies After a Deploy

Drill 12.06, 2026-10-28. Diagnosed from dashboards, alerts, traces, the context log and the service log only. Times in UTC.

## Symptom

A customer was told they could return an item "within 21 days of delivery". The policy says 30. No dashboard moved and no alert fired.

## Timeline

| Time | Event | Evidence |
| --- | --- | --- |
| 01:09:02 | Release r12.05 starts; the policy index is unchanged | Log: `policy index refreshed: 0 chunks embedded` |
| 01:10:37 | "How long do I have to send something back?" answered "30 days" | Trace `595e68f73b9df4fab331fd73cb9f8125` |
| 01:12:25 | Release r12.06 deployed | `service.version` on spans |
| 01:12:29 | The index re-embeds 9 sections without a document change in the repository | Log: `9 chunks embedded`; 9 `embedding.call` traces with purpose `DOCUMENT` and no parent |
| 01:13:41 | The same question answered "21 days" | Trace `06127c01c237a2991fd9cc7d0bde81f5`; its context shows the section "within 21 days" |
| 01:16:29 | `PolicyAnswerEval`, run to reproduce, passes 12/12 and re-indexes the repository's documents | The table's `indexed_at`; the next answer says "30 days" |

## Root Cause (behavioral, from configuration)

r12.06 started with `POLICY_DIRECTORY` pointing at an older copy of `policies/`. The index refreshed from it as designed, and the assistant answered from it correctly: the failure was in what it was given, not in what it did. Nothing in the telemetry named the directory or when each document was indexed.

## What We Changed

* Configuration: the release's `POLICY_DIRECTORY` removed; the next start re-indexed the repository's documents.
* Code: the refresh runs in a `policy.refresh` span with its directory and counts; `retrieval.search` records when each document it found was indexed (`retrieval.indexed_at`); `Trajectory --find` finds a conversation's trace by its URL.
* Runbook: "A wrong policy answer after a deploy"; never run an evaluation against the service's database during an incident.

## What Would Have Found It Sooner

A post-deploy check that asks the policy answer set's questions of the running service, read-only (open). The SLOs could not: the hand-over share moved by one answer.
