package com.tarkev.ordersupport.returns;

import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.workflow.Workflow;
import java.time.Duration;

/**
 * The return flow as a Temporal workflow. This code is replayed after every crash, so it is deterministic: no clock,
 * no randomness, no I/O. Everything else is an activity, whose result is recorded in the history.
 */
public class ReturnWorkflowImpl implements ReturnWorkflow {
    static final Duration PARCEL_DEADLINE = Duration.ofDays(14);

    private final ReturnActivities activities = Workflow.newActivityStub(ReturnActivities.class, ActivityOptions.newBuilder()
            .setStartToCloseTimeout(Duration.ofSeconds(10))
            .setRetryOptions(RetryOptions.newBuilder().setInitialInterval(Duration.ofSeconds(1)).setBackoffCoefficient(2)
                    .setMaximumInterval(Duration.ofMinutes(5)).build())
            .build());
    private String status = "REQUESTED";
    private boolean parcel;
    private Inspection inspection;

    @Override
    public String run(ReturnRequest request) {
        String caseId = Workflow.getInfo().getWorkflowId();
        String label = activities.issueLabel(caseId, request.orderId());
        status = "LABEL_SENT";
        activities.notifyCustomer(caseId + ":label", request.customerId(),
                "Your return label for order " + request.orderId() + " is " + label + ".");
        if (!Workflow.await(PARCEL_DEADLINE, () -> parcel)) {
            status = "CLOSED_NO_PARCEL";
            activities.notifyCustomer(caseId + ":closed", request.customerId(),
                    "No parcel for order " + request.orderId() + " arrived within 14 days; the return is closed.");
            return status;
        }
        status = "PARCEL_RECEIVED";
        Workflow.await(() -> inspection != null);
        if (!inspection.approved()) {
            activities.notifyCustomer(caseId + ":rejected", request.customerId(),
                    "The item from order " + request.orderId() + " cannot be refunded; the support team will contact you.");
            return status;
        }
        String outcome = activities.refund(caseId, request.orderId(), request.customerId());
        status = "REFUNDED";
        activities.notifyCustomer(caseId + ":refunded", request.customerId(),
                "Your return of order " + request.orderId() + " is complete (" + outcome + ").");
        return status;
    }

    @Override
    public void parcelReceived() {
        parcel = true;
    }

    @Override
    public String status() {
        return status;
    }

    @Override
    public void validateInspection(Inspection inspection) {
        if (!status.equals("PARCEL_RECEIVED")) {
            throw new IllegalStateException("The return is " + status + "; only a received parcel can be inspected.");
        }
        if (inspection.inspectorId() == null || inspection.inspectorId().isBlank()) {
            throw new IllegalArgumentException("An inspection needs the inspector's id.");
        }
        if (!inspection.approved() && (inspection.note() == null || inspection.note().isBlank())) {
            throw new IllegalArgumentException("A rejection needs a note for the support team.");
        }
    }

    @Override
    public String inspect(Inspection inspection) {
        this.inspection = inspection;
        status = inspection.approved() ? "APPROVED" : "REJECTED";
        return status;
    }
}
