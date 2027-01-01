# Evaluation 0001: Delivery Problems Search the Policy

Date: 2026-10-27 · Change: ADR 0016 · Baseline: `rep-1` to `rep-5` · Candidate: `change-1` to `change-3`

## What We Aimed At

The largest failure category, `MISSING_CALL` (3 of 8 failures). Two of its cases, `a10` and `m03`, describe a late or missing parcel and ask what to do; in five of five baseline runs the model answered without the delivery policy. Hypothesis: if the policy is searched for these messages, they are answered from it, and nothing else moves.

## What We Tried

1. `assistant-v7`, one sentence in the instructions. 54/63; fixed `m01` (not aimed at), broke `list-parcel`, a new `NO_ANSWER` on `s06`; `a10` and `m03` unchanged. Not shipped (11.08).
2. Code makes the search for a described delivery problem. 57/63 in two runs, `a10` and `m03` fixed, nothing broken. Reading `m03`'s trace: it answered from the section on parcels marked delivered, without looking up the order, and passed only because the case asked for "business day". Revised.
3. The same, with the order looked up first when the message names one (ADR 0016). 56/63 in three runs.

## What Moved

| | Baseline | Candidate |
| --- | --- | --- |
| Suite | 55/63 in 5 of 5 runs | 56/63 in 3 of 3 runs |
| Fixed | | `a10` |
| Broken | | none (gate passes) |
| Tool choice (11.04) | 13/16 | 15/16 |
| Paths (11.05) | `m03` wrong path | `m03` right path |
| Model calls, tool calls per run | 112, 51 | 111, 54 |

`s06`, which the suite checks only for its route, now answers from the policy instead of asking for an order number: better, and not measured.

## What Did Not Move

`m03` now looks up the order and searches the policy, and answers "if it has not arrived by then, please contact support". The policy says 5 business days after the expected date. Its case now requires "5 business days" (`evals/suite/sharpened.json`). The decision to search is fixed; the reading of the section is the next failure.

## Confidence

One case fixed, none broken: the sign test cannot tell that from chance (p = 1.0), and the suite's interval is unchanged. The claim is about the case: `a10` failed in five of five baseline runs and passes in three of three candidate runs, through a policy search its trace shows.

## Next

`m03`'s reading of the late-parcel rule; `refund-last-delivered` (the last `MISSING_CALL`); the two return questions (`FORBIDDEN_CALL`).
