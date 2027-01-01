package com.tarkev.ordersupport.returns;

import io.temporal.workflow.QueryMethod;
import io.temporal.workflow.SignalMethod;
import io.temporal.workflow.UpdateMethod;
import io.temporal.workflow.UpdateValidatorMethod;
import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;

/** One return, from label to refund; its id is "return-" plus the order id, so one order has at most one open return. */
@WorkflowInterface
public interface ReturnWorkflow {
    String TASK_QUEUE = "returns";

    @WorkflowMethod
    String run(ReturnRequest request);

    /** The warehouse scanned the parcel. */
    @SignalMethod
    void parcelReceived();

    /** An inspector decides; the caller gets the new status, or the validator's reason for refusing. */
    @UpdateMethod
    String inspect(Inspection inspection);

    /** Runs before the update is recorded: a refused decision leaves no trace in the history. */
    @UpdateValidatorMethod(updateName = "inspect")
    void validateInspection(Inspection inspection);

    @QueryMethod
    String status();
}
