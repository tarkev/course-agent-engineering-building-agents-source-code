package com.tarkev.ordersupport.returns;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.tools.RequestRefundTool;
import com.tarkev.ordersupport.tools.ToolContext;
import io.opentelemetry.api.trace.TracerProvider;
import io.temporal.api.enums.v1.EventType;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowException;
import io.temporal.client.WorkflowFailedException;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowUpdateException;
import io.temporal.failure.CanceledFailure;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.testing.WorkflowReplayer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The workflow on Temporal's in-memory test server, whose clock skips ahead when every workflow is waiting. */
class ReturnWorkflowTest {
    private TestWorkflowEnvironment env;
    private final RefundRequests refunds = new RefundRequests();
    private final InMemoryCarrier carrier = new InMemoryCarrier();
    private final LoggedNotifications notifications = new LoggedNotifications();

    @BeforeEach
    void startWorker() {
        env = TestWorkflowEnvironment.newInstance();
        var worker = env.newWorker(ReturnWorkflow.TASK_QUEUE);
        worker.registerWorkflowImplementationTypes(ReturnWorkflowImpl.class);
        worker.registerActivitiesImplementations(new ReturnActivitiesImpl(carrier, new InMemoryOrders(), refunds, notifications,
                TracerProvider.noop().get("test")));
        env.start();
    }

    @AfterEach
    void stop() {
        env.close();
    }

    private ReturnWorkflow start(String orderId) {
        var workflow = env.getWorkflowClient().newWorkflowStub(ReturnWorkflow.class, WorkflowOptions.newBuilder()
                .setWorkflowId("return-" + orderId).setTaskQueue(ReturnWorkflow.TASK_QUEUE).build());
        WorkflowClient.start(workflow::run, new ReturnRequest(orderId, "C-100"));
        return workflow;
    }

    @Test
    void aReturnRunsFromLabelToRefundAndReplaysDeterministically() throws Exception {
        var workflow = start("1044");
        env.sleep(Duration.ofDays(3));
        workflow.parcelReceived();
        assertEquals("APPROVED", workflow.inspect(new Inspection("I-7", true, null)));

        assertEquals("REFUNDED", env.getWorkflowClient().newUntypedWorkflowStub("return-1044").getResult(String.class));
        assertEquals(1, refunds.all().size());
        assertEquals(1, carrier.labelsIssued());
        assertEquals(3, notifications.sent().size());   // the label, the packing instructions, the refund

        WorkflowReplayer.replayWorkflowExecution(env.getWorkflowClient().fetchHistory("return-1044"), ReturnWorkflowImpl.class);
    }

    @Test
    void noParcelWithinFourteenDaysClosesTheReturnWithoutARefund() {
        start("1044");
        env.sleep(Duration.ofDays(15));

        assertEquals("CLOSED_NO_PARCEL", env.getWorkflowClient().newUntypedWorkflowStub("return-1044").getResult(String.class));
        assertEquals(0, refunds.all().size());
    }

    @Test
    void anInspectionIsRefusedBeforeTheParcelWithoutANoteAndAfterTheFirstDecision() {
        var workflow = start("1044");
        env.sleep(Duration.ofMinutes(1));
        assertThrows(WorkflowUpdateException.class, () -> workflow.inspect(new Inspection("I-7", true, null)));
        workflow.parcelReceived();
        assertThrows(WorkflowUpdateException.class, () -> workflow.inspect(new Inspection("I-7", false, " ")));
        assertEquals("APPROVED", workflow.inspect(new Inspection("I-7", true, null)));
        // refused by the validator, or the case is already closed: either way not recorded
        assertThrows(WorkflowException.class, () -> workflow.inspect(new Inspection("I-9", false, "Scratched")));

        assertEquals("REFUNDED", env.getWorkflowClient().newUntypedWorkflowStub("return-1044").getResult(String.class));
        assertEquals(1, refunds.all().size());
        assertEquals(1, env.getWorkflowClient().fetchHistory("return-1044").getHistory().getEventsList().stream()
                .filter(e -> e.getEventType() == EventType.EVENT_TYPE_WORKFLOW_EXECUTION_UPDATE_ACCEPTED).count());
    }

    @Test
    void aReturnForTheSameOrderOpensOnce() {
        var returns = new TemporalReturns(env.getWorkflowClient());
        assertEquals(returns.start("1045", "C-100"), returns.start("1045", "C-100"));
        env.sleep(Duration.ofMinutes(1));
        assertEquals(1, carrier.labelsIssued());
    }

    @Test
    void sendingAnItemBackStartsTheReturnInsteadOfAskingAPerson() {
        // a fixed day inside 1044's return window: the window is checked in code since 10.04
        var tool = new RequestRefundTool(new InMemoryOrders(), refunds, Clock.fixed(Instant.parse("2026-10-24T09:00:00Z"), ZoneOffset.UTC),
                new TemporalReturns(env.getWorkflowClient()));
        var result = tool.execute(new ToolContext("C-100", "r-1"),
                Map.of("orderId", "1044", "problem", "sending_back", "reason", "It does not fit."));

        assertEquals("return_started", result.outcome());
        assertTrue(result.content().contains("return-1044"));
        assertEquals(0, refunds.all().size());
    }

    @Test
    void aCancelledReturnVoidsItsLabelAndTellsTheCustomer() throws Exception {
        var workflow = start("1044");
        env.sleep(Duration.ofDays(2));
        env.getWorkflowClient().newUntypedWorkflowStub("return-1044").cancel();

        var failure = assertThrows(WorkflowFailedException.class,
                () -> env.getWorkflowClient().newUntypedWorkflowStub("return-1044").getResult(String.class));
        assertTrue(failure.getCause() instanceof CanceledFailure);
        assertEquals("CANCELLED", workflow.status());
        assertEquals(1, carrier.labelsVoided());
        assertTrue(notifications.sent().stream().anyMatch(m -> m.contains("is cancelled")));
        WorkflowReplayer.replayWorkflowExecution(env.getWorkflowClient().fetchHistory("return-1044"), ReturnWorkflowImpl.class);
    }
}
