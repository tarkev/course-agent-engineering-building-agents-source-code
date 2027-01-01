# ADR 0013: Policy Vectors in PostgreSQL, Searched Exactly

Status: accepted · Date: 2026-10-27

## Context

The assistant searches the shop's policy documents by meaning (9.04): three documents, a few hundred chunks at most. A search took about 30 ms: 25 ms embedding the question, 2 to 5 ms in PostgreSQL.

## Options

1. Vectors in each instance's memory, compared in Java.
2. pgvector in the assistant's PostgreSQL, exact search.
3. A dedicated vector database next to PostgreSQL.

## Decision

Option 2, exact search, no vector index. Each chunk records its embedding model and a content hash.

## Consequences

* One store to run, back up and erase from (9.03).
* A vector index only with its recall measured on the labelled set (9.08).

## Rejected Alternative and Why

Option 3: a second store with a copy of the documents, to keep in step, secure and erase from, for a few hundred vectors. What would change it: a corpus where exact search no longer meets the latency budget (9.05).
