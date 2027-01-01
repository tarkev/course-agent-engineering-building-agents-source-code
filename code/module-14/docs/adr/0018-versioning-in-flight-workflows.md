# ADR 0018: Versioning In-Flight Workflows

Status: accepted · Date: 2026-10-28

## Context

A return runs for up to 14 days waiting for its parcel, and for as long as its inspection takes. Every release replays the running returns on the new code. Adding a packing notification before the parcel wait broke the replay of `return-1044`, started a day earlier: its next workflow task failed with `NonDeterministicException` and its status query returned HTTP 500 until the release was replaced (13.04). The agent loop has no state between requests (8.01), so prompts and tools change between requests without versioning.

## Options

1. Deploy workflow changes as they are, after the running returns have closed.
2. Version each change in the code (`Workflow.getVersion`): old histories take the old path, new returns the new one.
3. A new workflow type, or Temporal's worker versioning, with the old code deployed until its returns close.

## Decision

Option 2 for changes to a running workflow; option 3 for a rewrite. Every change to `ReturnWorkflowImpl` ships with `ReturnHistoriesTest` replaying histories exported from production that week. An old path is removed after no return started before its release is running.

## Consequences

* A change that would break a running return fails a test before the release, not a return after it.
* The workflow keeps one branch per change until its returns close; inspections without a deadline can keep a branch alive indefinitely.
* The replayer compares commands, not their arguments: a changed timer duration replays without error and changes running returns silently, so a duration is versioned like a step.

## Rejected Alternative and Why

Option 1: returns wait on customers and inspectors, so "after they have closed" never comes on a schedule, and nothing stops a release that does not wait.

What would change it: worker versioning in the Temporal service the shop runs, measured on a drained and an undrained release.
