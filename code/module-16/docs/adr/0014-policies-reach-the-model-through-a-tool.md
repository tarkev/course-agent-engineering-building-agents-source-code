# ADR 0014: Policies Reach the Model Through a Tool

Status: accepted · Date: 2026-10-27

## Context

Customers ask about the shop's rules (refund payouts, returns, shipping, cancellations), and since 5.08 the assistant had no source for them. The policy index (ADR 0013) finds the right section in the top three for 30 of 30 labelled questions (9.08).

## Options

1. Code retrieves for every message and puts the sections in the context.
2. A read tool, `search_policy`, offered on every route.
3. A policy category in the classifier, with retrieval in code for it.

## Decision

Option 2, with `AnswerCheck` requiring durations and amounts in an answer to appear in a retrieved section or a tool result. Measured: 11 of 12 policy questions answered correctly in three runs (9.10), the model calling the tool for 10 of 12.

## Consequences

* Each policy answer costs a model step and an embedding call (about 1,000 prompt tokens on `OTHER`); `OTHER`'s budget was raised for it.
* Policy documents are a source the assistant quotes: every change runs `RetrievalEval` and `PolicyAnswerEval`.
* A question the model does not recognise as a rule question gets no retrieval.

## Rejected Alternative and Why

Option 1: a search and about 250 tokens on every request, mostly status questions that must then ignore the sections.

What would change it: a share of policy questions answered without the tool high enough that the tokens of option 1 cost less than the hand-overs.
