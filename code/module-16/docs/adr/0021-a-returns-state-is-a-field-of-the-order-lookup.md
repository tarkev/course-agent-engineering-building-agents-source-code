# ADR 0021: A Return's State Is a Field of the Order Lookup

Status: accepted · Date: 2026-10-29

## Context

Customers ask where their return is. The suite's four return-status cases all failed without it (16.01); two
proposed a return the customer had already started.

## Options

1. A returns agent with its own prompt and tool. 2. A `get_return_status` tool. 3. A field of `get_order_status`
for delivered orders: state and meaning, both written by code.

## Decision

Option 3, read from the return flow within 1 s; no answer gives `unknown`, never `none`.

## Consequences

* Suite 55 → 58 of 67; two of the four new cases pass; about 40 prompt tokens per delivered order looked up.

## Rejected Alternative and Why

Option 1: a second routing decision and a handoff for one fact the lookup can carry (10.04). Option 2 is the next
step if the field keeps being ignored (`return-money-1044`).
