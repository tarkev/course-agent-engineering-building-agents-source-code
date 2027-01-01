# ADR 0012: No Memory Across Conversations

Status: accepted · Date: 2026-10-27

## Context

Each conversation started empty and lived in the service's memory (8.01). The support team asked for the assistant to remember customers. Measured with `MemoryKindsExperiment` (9.01): with yesterday's transcript in the context the model made no lookup for an order it had seen (six of six runs) and stated a state that had changed overnight (two runs); model-written notes kept answers on the record but recorded a refund as "successfully processed" in two of six writings, and cost 22 % more prompt tokens.

## Options

1. Transcripts of earlier conversations in the context.
2. Notes the model writes at the end of each conversation.
3. No memory across conversations: each conversation's history kept durably; what customers come back about is read from the record.

## Decision

Option 3. The refund request becomes part of each order's record in the read tools. Each conversation's history becomes durable (9.02).

## Consequences

* A customer who comes back without an order number is shown their orders or asked; a reference such as "the lamp" needs the order's items (9.07).
* Every fact a returning customer asks about must be in the record; a question the record cannot answer is a change to the record, not to memory.

## Rejected Alternative and Why

Option 2: notes are claims with no source and no expiry, which the customer cannot see or correct. The one useful thing they carried, which order "the lamp" is, belongs to the record.

What would change it: a preference the record cannot hold and customers keep repeating (a language, a contact channel), stored as what the customer stated, shown to them, with an expiry.
