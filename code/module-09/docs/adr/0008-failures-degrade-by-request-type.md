# ADR 0008: Model Failures Degrade by Request Type, Inside a Deadline

Status: accepted · Date: 2026-10-26

## Context

Before Module 6 a model failure crashed the request (8 of 10 with one call in three refused, 6.02), a slow model made requests as slow as the slowest call allowed, and a stopped request said "I could not finish" with the answer in its results. The chaos run of 6.08 put the service behind Toxiproxy with the model healthy, slow, hanging and down.

## Options

1. Fail the request on any model failure.
2. Retry until the model answers.
3. Retry transient failures once, bound every request by its type's deadline, and step down a ladder: answers from results for read types, a person for writes.

## Decision

Option 3: `ResilientModelClient` (6.02), `RequestBudgets` and `Deadline` (6.05), `FactsAnswer` and the ladder (6.06).

## Consequences

* No request in the chaos run took longer than 12.3 seconds or returned an error, in any phase.
* With the model down or hanging, four of twelve requests were still answered from the store; the other eight went to the support team.
* Errors no longer show failure: the runbook alerts on routing fallbacks, model availability and outcome shares.
* A write never steps down to an answer, so every outage becomes work for the support team in proportion to write traffic.

## Rejected Alternative and Why

Option 2: a hanging model makes every request wait without limit, and retries add load to a struggling server. Option 1: one failed call in three crashed most requests.

What would change it: a second model as a fallback rung (Module 13), measured before it is trusted.
