package com.tarkev.ordersupport.returns;

import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.failure.CanceledFailure;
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
    static final String PACKING = "Pack the item, in its original box if you still have it, attach the label, and drop the "
            + "parcel at any parcel shop within 14 days.";

    @Override
    public String run(ReturnRequest request) {
        String caseId = Workflow.getInfo().getWorkflowId();
        try {
            String label = activities.issueLabel(caseId, request.orderId());
            status = "LABEL_SENT";
            activities.notifyCustomer(caseId + ":label", request.customerId(),
                    "Your return label for order " + request.orderId() + " is " + label + ".");
            // 13.04: returns started before this change have no packing step; their histories replay the old path
            if (Workflow.getVersion("packing-instructions", Workflow.DEFAULT_VERSION, 1) == 1) {
                activities.notifyCustomer(caseId + ":packing", request.customerId(), PACKING);
            }
            if (!Workflow.await(PARCEL_DEADLINE, () -> parcel)) {
                status = "CLOSED_NO_PARCEL";
                activities.notifyCustomer(caseId + ":closed", request.customerId(),
                        "No parcel for order " + request.orderId() + " arrived within 14 days; the return is closed.");
                return status;
            }
            status = "PARCEL_RECEIVED";
            Workflow.await(() -> inspection != null);
        } catch (CanceledFailure cancelled) {
            cleanUp(caseId, request);
            throw cancelled;
        }
        if (!inspection.approved()) {
            activities.notifyCustomer(caseId + ":rejected", request.customerId(),
                    "The item from order " + request.orderId() + " cannot be refunded; the support team will contact you.");
            return status;
        }
        // an approved refund is paid even if a cancellation arrives now: it runs where cancellation does not reach
        Workflow.newDetachedCancellationScope(() -> {
            String outcome = activities.refund(caseId, request.orderId(), request.customerId());
            status = "REFUNDED";
            activities.notifyCustomer(caseId + ":refunded", request.customerId(),
                    "Your return of order " + request.orderId() + " is complete (" + outcome + ").");
        }).run();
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

    /** Voids the label and tells the customer, in a scope the cancellation does not reach. */
    private void cleanUp(String caseId, ReturnRequest request) {
        Workflow.newDetachedCancellationScope(() -> {
            activities.voidLabel(caseId);
            activities.notifyCustomer(caseId + ":cancelled", request.customerId(), "Your return of order "
                    + request.orderId() + " is cancelled" + (parcel ? "; the support team will contact you." : "."));
        }).run();
        status = "CANCELLED";
    }
}
