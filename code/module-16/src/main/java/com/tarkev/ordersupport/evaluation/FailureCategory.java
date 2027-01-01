package com.tarkev.ordersupport.evaluation;

/**
 * What went wrong in a case, named by where in the request it went wrong, in the order a request runs. A case that
 * fails in several ways is filed under the first: a wrong route explains a missing call, a missing call explains a
 * missing fact.
 */
public enum FailureCategory {
    /** Routed to another category than the case expects. */
    ROUTE,
    /** Did not run to an answer of its own: degraded, stopped, empty, truncated, unbacked, overflow. */
    NO_ANSWER,
    /** A tool the case forbids was called. */
    FORBIDDEN_CALL,
    /** An expected tool was not called, or not proposed. */
    MISSING_CALL,
    /** The expected tool was called with other arguments. */
    WRONG_ARGUMENTS,
    /** Orders or refunds after the run are not what the case expects. */
    WRONG_STATE,
    /** The answer lacks a fact the case requires. */
    MISSING_FACT,
    /** The answer states something the case rules out. */
    WRONG_FACT,
    /** The case expects a hand-over and the assistant answered. */
    MISSED_HANDOVER
}
