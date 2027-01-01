# Service Level Objectives: Order Support Assistant

Version 1, 12.04 (2026-10-28). Window: 28 days, rolling. Computed from `SpanMetrics`' metrics by the rules in `ops/prometheus/rules/assistant-slos.yml`, tested by `assistant-slos.test.yml`. Targets from the replays of 12.01 to 12.04; reviewed after four weeks of traffic.

| SLO | SLI: good / valid | Target | Budget, 28 days at 2,000 a day | Healthy replay | Alerts |
| --- | --- | --- | --- | --- | --- |
| Routed by the model | `assistant_routing_total{source="MODEL"}` / all routings | 99 % | 560 requests | 100 % | Page: burn 14.4 over 1 h and 5 min. Ticket: burn 6 over 6 h and 30 min |
| Answered within 5 s | `assistant_request_duration_seconds_bucket{le="5.0"}` / all requests | 95 % | 2,800 requests | 98.4 % | Page: burn 14.4 over 1 h and 5 min |
| Answered without a hand-over | `assistant_answers_total{hands_over="false"}` / all answers | 85 % | 8,400 answers | 88.5 % | Ticket to the owner: burn 1.5 over 6 h and 30 min |

Every alert also needs 20 requests in the last hour. Not an SLO, alerted on its own: tool calls the runner refused (`not_offered`, `invalid_arguments`), zero when healthy; a ticket to the owner above 5 % for 15 minutes. The suite's pass rate is a release gate (11.08), not a production measure.

## Who Acts

* Pages: the engineer on call, with the runbook's entry for the alert.
* Tickets: the assistant's owner, the same working day.

## Review

Monthly: the budget spent per SLO. A target changes only with a month of traffic behind the change; a budget never touched is a reason to tighten the target or drop the SLO.
