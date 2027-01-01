package com.tarkev.ordersupport.returns;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowExecutionAlreadyStarted;
import io.temporal.client.WorkflowNotFoundException;
import io.temporal.client.WorkflowOptions;
import java.time.Duration;
import java.util.Optional;

/** Starts the return workflow, one per order: the workflow id is the key, and a second start finds the first. */
public final class TemporalReturns implements Returns {
    private final WorkflowClient client;
    /** A customer's status question waits at most this long for the return; the tool's own limit is 2 s. */
    static final Duration READ_DEADLINE = Duration.ofSeconds(1);

    public TemporalReturns(WorkflowClient client) {
        this.client = client;
    }

    @Override
    public Optional<String> start(String orderId, String customerId) {
        String caseId = "return-" + orderId;
        var workflow = client.newWorkflowStub(ReturnWorkflow.class,
                WorkflowOptions.newBuilder().setWorkflowId(caseId).setTaskQueue(ReturnWorkflow.TASK_QUEUE).build());
        try {
            WorkflowClient.start(workflow::run, new ReturnRequest(orderId, customerId));
        } catch (WorkflowExecutionAlreadyStarted e) {
            // already open: the customer asked again, and gets the same case
        }
        return Optional.of(caseId);
    }

    @Override
    public Optional<String> state(String orderId) {
        var workflow = client.newWorkflowStub(ReturnWorkflow.class, "return-" + orderId);
        try {
            return Optional.of(TemporalCalls.within(READ_DEADLINE, workflow::status));
        } catch (WorkflowNotFoundException e) {
            return Optional.empty();
        }
    }
}
