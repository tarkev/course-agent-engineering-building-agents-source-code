# Capacity Note: Order Support Assistant

Version 1, 13.07 (2026-10-28). Measured on one laptop: one Ollama (`gemma4:e2b` primary, `qwen3:8b` fallback on the same machine), one instance with two admission slots. Every number below is a measurement or a named assumption.

## Assumptions

* Traffic: 2,000 messages a day, 10 % in the peak hour (since 3.10); the suite's mix of routes (18 status, 7 other, 38 that may write, of 63).
* The fallback provider is independent of the primary in production; on the laptop it is not.

## Measured

| Condition | Load | Answer time, median (worst) | Refused attempts | Sent to a person |
| --- | --- | --- | --- | --- |
| Healthy | 12 a minute | 2.6–3.4 s per minute (10.2 s cold) | 0 | 14 % |
| Burst, 8 at once (13.02) | 8 at once | last answer 22.5 s | retried until admitted | not measured |
| Primary hanging, fallback, 13.07 change | 12 a minute | 6.2–12.1 s (37.1 s) | 35 in 5 min | 86 % |
| Primary hanging, before the change | 12 a minute | 5.4–17.4 s (50.6 s) | 75 in 5 min | 92 % |

Unexplained: in the second run, minutes 14 and 15, after the outage, had a slow tail (24.3 s worst, 5 customers retried).

Capacity of one Ollama machine with two slots: about 21 messages a minute (8 in 22.5 s), 1,280 an hour.

## What It Means

* At the assumed peak (200 an hour) one machine runs at 16 %; at the drill's load (720 an hour) at 56 %.
* At 10x (2,000 in the peak hour): 1.6 machines at full use; plan 3, with admission per machine (13.06).
* An hour's primary outage at the drill's load sends about 620 of 720 customers to a person: the support team, not the model, limits that hour, unless a fallback passes the gate for writes (ADR 0017).
* The fallback carries the reads, about 40 % of messages (290 an hour at the drill's load), within its rate limit.

## Review

After each drill, each change of model, hardware or slots, and each month of traffic: replace an assumption with a measurement.
