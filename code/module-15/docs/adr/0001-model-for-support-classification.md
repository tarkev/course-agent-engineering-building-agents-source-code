# ADR 0001: The Model for Support Classification

Status: accepted · Date: 2026-10-24

## Context

Support mail is routed by a model classifier (ADR 0002). The model must support structured output, run without sending customer text off the machine, and answer within about a second warm. Measured with `SampleRun` on the 20-message labelled sample, prompt `classify-json-v1`, temperature 0, warm runs (ledger rows of 2026-10-24).

## Options

| Model | Route accuracy | Order ids | Median per message | Total, 20 messages | Size |
| --- | --- | --- | --- | --- | --- |
| `gemma4:e2b` (b37049369adf) | 18/20 | 20/20 | 692 ms | 14.0 s | 4.6 GB |
| `qwen3:8b` (500a1f067a9f) | 19/20 | 20/20 | 907 ms | 18.2 s | 5.2 GB |
| A hosted model | not measured | | | | |

## Decision

Use `gemma4:e2b`.

## Consequences

* The two known misroutes (s09, s17: a keyword without its meaning) remain; both land in a queue where a person re-routes them.
* Latency stays under one second per message warm on the development laptop.
* The model ID is recorded with every measurement; a pull that changes it requires a new `SampleRun`.

## Rejected Alternative and Why

`qwen3:8b` was one message better (s17) and 30 percent slower. One message in twenty, on a sample the team wrote, does not establish a difference. Revisit when the labelled sample has at least 100 messages drawn from real mail: switch if `qwen3:8b` is ahead by five or more points there and still meets the latency target. A hosted model was not measured: it would add a key, a per-token bill and an external data processor (2.05), and nothing yet shows the local models are insufficient.
