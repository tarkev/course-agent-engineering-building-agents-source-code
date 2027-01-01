package com.tarkev.ordersupport.service;

import com.tarkev.ordersupport.returns.Inspection;
import com.tarkev.ordersupport.returns.ReturnWorkflow;
import com.tarkev.ordersupport.returns.ReturnsUnavailable;
import com.tarkev.ordersupport.returns.TemporalCalls;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowNotFoundException;
import io.temporal.client.WorkflowUpdateException;
import io.temporal.failure.ApplicationFailure;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** The warehouse's and the inspectors' side of a return. Internal: the gateway authenticates inspectors (Module 13). */
@RestController
@ConditionalOnProperty(name = "assistant.returns.enabled", havingValue = "true", matchIfMissing = true)
class ReturnsController {
    private static final Logger LOG = LoggerFactory.getLogger(ReturnsController.class);
    private static final String CLOSED = "No open return with this id; it may have closed.";

    record InspectionRequest(boolean approved, @Size(max = 500) String note) {
    }

    record CaseStatus(String caseId, String status) {
    }

    record Refusal(String caseId, String reason) {
    }

    private final WorkflowClient client;
    private final Counter refusals;

    ReturnsController(WorkflowClient client, MeterRegistry registry) {
        this.client = client;
        this.refusals = registry.counter("returns.inspection.refused");
    }

    @PostMapping("/returns/{caseId}/parcel")
    CaseStatus parcelReceived(@PathVariable String caseId) {
        var workflow = client.newWorkflowStub(ReturnWorkflow.class, caseId);
        workflow.parcelReceived();
        return new CaseStatus(caseId, workflow.status());
    }

    @PostMapping("/returns/{caseId}/inspection")
    ResponseEntity<?> inspect(@PathVariable String caseId, @RequestHeader("X-Inspector-Id") String inspectorId,
            @Valid @RequestBody InspectionRequest request) {
        try {
            String status = client.newWorkflowStub(ReturnWorkflow.class, caseId)
                    .inspect(new Inspection(inspectorId, request.approved(), request.note()));
            return ResponseEntity.ok(new CaseStatus(caseId, status));
        } catch (WorkflowUpdateException e) {
            // refused by the validator: not in the workflow's history, so counted and logged here
            String reason = e.getCause() instanceof ApplicationFailure failure ? failure.getOriginalMessage() : e.getMessage();
            return refused(caseId, inspectorId, HttpStatus.CONFLICT, reason);
        } catch (WorkflowNotFoundException e) {
            return refused(caseId, inspectorId, HttpStatus.NOT_FOUND, CLOSED);
        }
    }

    private ResponseEntity<Refusal> refused(String caseId, String inspectorId, HttpStatus status, String reason) {
        refusals.increment();
        LOG.info("inspection refused: case {}, inspector {}: {}", caseId, inspectorId, reason);
        return ResponseEntity.status(status).body(new Refusal(caseId, reason));
    }

    @GetMapping("/returns/{caseId}")
    CaseStatus status(@PathVariable String caseId) {
        var workflow = client.newWorkflowStub(ReturnWorkflow.class, caseId);
        return new CaseStatus(caseId, TemporalCalls.within(STAFF_DEADLINE, workflow::status));
    }

    @ExceptionHandler(WorkflowNotFoundException.class)
    ResponseEntity<Refusal> closedOrUnknown(WorkflowNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new Refusal(e.getExecution().getWorkflowId(), CLOSED));
    }

    /** The support team cancels a return; the workflow voids the label and tells the customer (13.02). */
    @DeleteMapping("/returns/{caseId}")
    ResponseEntity<CaseStatus> cancel(@PathVariable String caseId) {
        client.newUntypedWorkflowStub(caseId).cancel();
        return ResponseEntity.accepted().body(new CaseStatus(caseId, "CANCEL_REQUESTED"));
    }

    /** A staff read waits at most this long for Temporal (16.02); in 15.02 a paused server held one past 15 s. */
    static final Duration STAFF_DEADLINE = Duration.ofSeconds(2);

    @ExceptionHandler(ReturnsUnavailable.class)
    ResponseEntity<Refusal> unavailable(ReturnsUnavailable e) {
        LOG.warn("return flow unavailable: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header("Retry-After", "30")
                .body(new Refusal(null, "The return system did not answer; try again shortly."));
    }
}
