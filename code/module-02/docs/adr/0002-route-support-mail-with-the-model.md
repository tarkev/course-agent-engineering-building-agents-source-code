# ADR 0002: Route Support Mail with the Model, Not the Keyword Filter

Status: accepted · Date: 2026-10-24

## Context

The keyword filter misroutes support mail into the general queue, where a person reads and moves it. The labelled sample (20 messages) and `SampleRun` measure both: the filter routes 10 of 20 correctly; the model router (`gemma4:e2b`, ADR 0001) routes 18 of 20, with order ids 20 of 20.

## Options

1. Keep the keyword filter, extending its rules.
2. Route with the model behind content checks, falling back to the rules when a keyword matches and to a person otherwise (2.09).
3. Run both and route by the model only when they agree.

## Decision

Option 2.

## Consequences

Cost, at an assumed volume of 2,000 messages a day and an assumed reference price of 0.20 USD per million input tokens and 0.80 USD per million output tokens (round numbers chosen for comparisons in this course, not a provider's price list):

| Per message (warm) | Per 1,000 messages | Per month (60,000) | At ten times the volume |
| --- | --- | --- | --- |
| 261 tokens in, 23 out, 0.7 s | about 0.07 USD | about 4.25 USD | about 42.50 USD |

The cost that matters more is people's time. At the sample's rates, the filter would misroute about 1,000 messages a day and the model about 200. If moving a misrouted message takes a person one minute (an assumption to check with the support team), that is about 17 hours a day against 3.

* Model time: about 23 minutes a day on one laptop at 2,000 messages; at ten times the volume almost four hours, which needs the queueing and concurrency design of Module 13.
* The router's decision is advisory: a category moves a message to a queue; it grants no refund or cancellation. Authority stays in code.
* The lever if cost grows: the prompt is 260 tokens per message, mostly definitions; shortening them or routing obvious keyword matches with the rules first both cut tokens, and `SampleRun` measures the effect.

## Rejected Alternative and Why

Option 1: it misroutes half the sample, and its misses are the messages that cost a person's time. More rules fix the keyword-without-meaning cases at best, not the six messages that have no keyword at all. Option 3: the two disagree on eight sample messages and the model is right on all eight, while both of the model's mistakes (s09, s17) are messages where the rules agree with it. Requiring agreement would send eight correct routes to the fallback and catch none of the errors.
