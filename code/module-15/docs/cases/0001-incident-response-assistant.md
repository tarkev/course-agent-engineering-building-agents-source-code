# Design Case 0001: An Incident-Response Assistant

Version 1, 15.04 (2026-10-29). A system outside the order-support domain, designed and reviewed with the course's
rubric. Requirements from the platform team; assumptions labelled.

## Requirements

* For: the on-call engineers of four services (the Order Support Assistant among them), six people in rotation.
* When a page fires: within 2 minutes, post to the on-call channel the runbook section that applies, the first
  check, the evidence it is based on, and a draft status update for the support team.
* Also on request: an engineer pastes a complaint or a query result ("240 rows with outcome 401") and asks which
  section applies.
* Never: change anything in production. Rollbacks and breakers stay with the engineer and the existing tools.

## Assumptions

* About 25 pages and 60 tickets a month across the four services (the platform team's count of the last quarter).
* Every alert carries a runbook section in its annotation (true for the assistant since 12.04; assumed for the others).
* Telemetry contains customers' text: the context log, `tool.arguments` (12.05), log lines.
* The model server the incident assistant uses may be the one that is down.

## Design


### Components and the Model's Role

| Component | Responsibility | State | Model's role | Decided by code |
| --- | --- | --- | --- | --- |
| Alert intake | One run per Alertmanager group | Seen groups, 10 minutes | None | Deduplication, rate limit |
| Evidence collector | Fixed queries per alert: panels, three traces' allow-listed attributes, deploys of the last 24 h | None | None | The allow-list (no message text, no context log) |
| Proposal | Section, first check, status draft | None | Proposes | Section exists; numbers appear in the evidence |
| Poster | One post per group: the alert's section, the evidence, the proposal if it passed | Incident record | None | Channel by service |
| Feedback | "Helpful" or "wrong" with the right section | Incident record | None | Becomes an eval case |

### State

* Incident record (PostgreSQL): the group, the evidence as posted, the proposal, the engineer's verdict. Own,
  durable: it is the eval set. Kept 90 days, without the evidence's customer-related fields.
* No conversation memory and no store of past incidents in the model's context: past incidents are eval cases, not
  context.

### Failure Modes

The table in 15.04. The decisive one: the model server is down during the incident it is asked about. The post then
goes out without a proposal, within the same 2 minutes.

### Security

* Untrusted inputs: everything in telemetry. Customer text is excluded at the collector by an allow-list of attributes;
  what remains is quoted to the model as data.
* Capabilities: none that change production. The assistant's credentials read Prometheus, Jaeger and the deploy log.
* The channel: posts contain service names and trace ids, never message text.

### Cost and Latency

* One model call per run: the runbook and the evidence, 3,436 to 3,537 tokens in and 62 to 105 out (the spike). At
  ADR 0002's reference price, under 0.001 USD a run; 85 runs a month cost about 0.07 USD. The budget that matters is time: one call within 30 s, or the post goes without it.
* The lever when the runbooks grow: send only the alert's service runbook, not all four.

### Alternatives

* No model (the rung, and the whole of version 0): already gives the section for every page.
* An agent with query and action tools: rejected (15.04).

### Observability

* Each run is a trace: `incident.group`, `incident.section`, `incident.section_exists`, `incident.unbacked_numbers`,
  `incident.proposal` (`posted`, `dropped`, `none`), `model.*`.
* Metric: right sections on the eval set per release; "wrong" verdicts per month.
