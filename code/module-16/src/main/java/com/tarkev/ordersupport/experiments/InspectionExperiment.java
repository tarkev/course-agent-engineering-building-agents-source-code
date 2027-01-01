package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.returns.InMemoryCarrier;
import com.tarkev.ordersupport.returns.Inspection;
import com.tarkev.ordersupport.returns.LoggedNotifications;
import com.tarkev.ordersupport.returns.ReturnActivitiesImpl;
import com.tarkev.ordersupport.returns.ReturnRequest;
import com.tarkev.ordersupport.returns.ReturnWorkflow;
import com.tarkev.ordersupport.returns.ReturnWorkflowImpl;
import io.opentelemetry.api.trace.TracerProvider;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowUpdateException;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.worker.WorkerFactory;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/** The approval as an Update: the same mistakes as with signals, and two inspectors deciding at the same moment. */
public final class InspectionExperiment {
    public static void main(String[] args) throws Exception {
        var client = WorkflowClient.newInstance(WorkflowServiceStubs.newLocalServiceStubs());
        var refunds = new RefundRequests();
        var factory = WorkerFactory.newInstance(client);
        var worker = factory.newWorker(ReturnWorkflow.TASK_QUEUE);
        worker.registerWorkflowImplementationTypes(ReturnWorkflowImpl.class);
        worker.registerActivitiesImplementations(new ReturnActivitiesImpl(new InMemoryCarrier(), new InMemoryOrders(), refunds,
                new LoggedNotifications(), TracerProvider.noop().get("experiment")));
        factory.start();

        String id = "inspection-" + System.currentTimeMillis();
        var workflow = client.newWorkflowStub(ReturnWorkflow.class,
                WorkflowOptions.newBuilder().setWorkflowId(id).setTaskQueue(ReturnWorkflow.TASK_QUEUE).build());
        WorkflowClient.start(workflow::run, new ReturnRequest("1044", "C-100"));
        while (!workflow.status().equals("LABEL_SENT")) {
            Thread.sleep(20);
        }
        System.out.println("early approval: " + attempt(workflow, new Inspection("I-7", true, null)));
        workflow.parcelReceived();
        System.out.println("rejection without a note: " + attempt(workflow, new Inspection("I-7", false, "")));
        var both = List.of(new Inspection("I-7", true, null), new Inspection("I-9", false, "Lamp shade cracked"));
        var answers = both.stream().map(i -> CompletableFuture.supplyAsync(() -> i.inspectorId() + " " + attempt(workflow, i)))
                .toList().stream().map(CompletableFuture::join).collect(Collectors.joining("\n  "));
        System.out.println("two inspectors at once:\n  " + answers);
        System.out.println("result: " + client.newUntypedWorkflowStub(id).getResult(String.class) + ", refunds: " + refunds.all().size());
        System.out.println("after completion: " + attempt(workflow, new Inspection("I-9", true, null)));
        System.out.println("history: " + client.fetchHistory(id).getHistory().getEventsList().stream()
                .map(e -> e.getEventType().name().replace("EVENT_TYPE_", ""))
                .filter(t -> t.contains("UPDATE") || t.contains("SIGNALED"))
                .collect(Collectors.groupingBy(t -> t, Collectors.counting())));
        factory.shutdownNow();
        System.exit(0);
    }

    static String attempt(ReturnWorkflow workflow, Inspection inspection) {
        long started = System.nanoTime();
        try {
            String status = workflow.inspect(inspection);
            return "accepted, " + status + " (" + (System.nanoTime() - started) / 1_000_000 + " ms)";
        } catch (WorkflowUpdateException e) {
            return "refused: " + e.getCause().getMessage().replaceAll("^message='([^']*)'.*", "$1")
                    + " (" + (System.nanoTime() - started) / 1_000_000 + " ms)";
        } catch (RuntimeException e) {
            return "failed: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }
}
