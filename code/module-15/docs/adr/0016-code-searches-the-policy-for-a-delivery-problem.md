# ADR 0016: Code Searches the Policy for a Described Delivery Problem

Status: accepted · Date: 2026-10-27

## Context

The suite's largest failure category after 11.03 was `MISSING_CALL`: messages that describe a late or missing parcel and ask what to do (`a10`, `m03`) never got the delivery policy searched, in five of five baseline runs. One sentence in the instructions (`assistant-v7`) did not change that, and moved three other cases (11.08).

## Options

1. A sentence in the instructions that names these messages as rule questions.
2. Code that recognises a described delivery problem and makes the lookups before the model's first step: the order, if the message names one, then `search_policy` with the message.
3. A separate route for delivery problems with a fixed workflow and no model choice of tools.

## Decision

Option 2. `DeliveryProblem.described` decides; the lookups run through the tool runner like the model's own calls, are traced as `tool.call` spans, and are marked `context.policy_prefetched`.

## Consequences

* `a10` is fixed in three runs; `m03` now looks the order up and searches, and still misreads the late-parcel rule.
* Three of 63 suite messages match; one more tool call and about a second each.
* A delivery problem phrased in words the pattern does not know gets the model's choice, as before: collect phrasings from traces where `routing.category` is `DELIVERY_PROBLEM` and no `search_policy` ran.

## Rejected Alternative and Why

Option 1: measured, it fixed neither case and broke one. Option 3: delivery problems mix questions the record answers with ones the policy answers; a fixed workflow would answer both the same way.

What would change it: a model that searches for these messages on its own, measured on the suite with this code switched off.
