package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.returns.Carrier;
import com.tarkev.ordersupport.returns.Inspection;
import com.tarkev.ordersupport.returns.LoggedNotifications;
import com.tarkev.ordersupport.returns.ReturnActivitiesImpl;
import com.tarkev.ordersupport.returns.ReturnRequest;
import com.tarkev.ordersupport.returns.ReturnWorkflow;
import com.tarkev.ordersupport.returns.ReturnWorkflowImpl;
import io.opentelemetry.api.trace.TracerProvider;
import io.temporal.api.enums.v1.EventType;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.worker.WorkerFactory;
import java.nio.file.Files;

/** The 8.03 crash on Temporal: process 1 halts inside the label activity, after the carrier issued the label; process 2 is a new worker. */
public final class WorkerCrashExperiment {
    static final String ID = "return-1044";

    public static void main(String[] args) throws Exception {
        var client = WorkflowClient.newInstance(WorkflowServiceStubs.newLocalServiceStubs());
        boolean crash = args[0].equals("crash");
        Carrier files = new CheckpointCrashExperiment.FileCarrier(args[1].equals("keyed"));
        Carrier carrier = !crash ? files : (key, orderId) -> {
            String label = files.issueLabel(key, orderId);
            System.out.println("process 1: carrier issued " + label + "; halting before the activity reports it");
            Runtime.getRuntime().halt(137);
            return label;
        };
        if (crash) {
            Files.createDirectories(CheckpointCrashExperiment.DIR);
            Files.deleteIfExists(CheckpointCrashExperiment.DIR.resolve("carrier-labels.txt"));
            try {
                client.newUntypedWorkflowStub(ID).terminate("new run of the experiment");
            } catch (RuntimeException noEarlierRun) {
            }
            var workflow = client.newWorkflowStub(ReturnWorkflow.class,
                    WorkflowOptions.newBuilder().setWorkflowId(ID).setTaskQueue(ReturnWorkflow.TASK_QUEUE).build());
            WorkflowClient.start(workflow::run, new ReturnRequest("1044", "C-100"));
        }
        long started = System.nanoTime();
        var refunds = new RefundRequests();
        var notifications = new LoggedNotifications();
        var factory = WorkerFactory.newInstance(client);
        var worker = factory.newWorker(ReturnWorkflow.TASK_QUEUE);
        worker.registerWorkflowImplementationTypes(ReturnWorkflowImpl.class);
        worker.registerActivitiesImplementations(new ReturnActivitiesImpl(carrier, new InMemoryOrders(), refunds,
                notifications, TracerProvider.noop().get("experiment")));
        factory.start();
        if (crash) {
            Thread.sleep(60_000);
            return;
        }
        var workflow = client.newWorkflowStub(ReturnWorkflow.class, ID);
        while (!workflow.status().equals("LABEL_SENT")) {
            Thread.sleep(50);
        }
        System.out.printf("process 2: LABEL_SENT %d ms after the worker started%n", (System.nanoTime() - started) / 1_000_000);
        receiveAndApprove(workflow);
        System.out.println("  result: " + client.newUntypedWorkflowStub(ID).getResult(String.class));
        System.out.println("  carrier labels: " + Files.readAllLines(CheckpointCrashExperiment.DIR.resolve("carrier-labels.txt")));
        System.out.println("  refunds: " + refunds.all().size() + ", notifications: " + notifications.sent().size());
        var events = client.fetchHistory(ID).getHistory().getEventsList();
        System.out.println("  history: " + events.size() + " events; activity attempts: " + events.stream()
                .filter(e -> e.getEventType() == EventType.EVENT_TYPE_ACTIVITY_TASK_STARTED)
                .map(e -> e.getActivityTaskStartedEventAttributes().getAttempt()).toList());
        factory.shutdownNow();
        System.exit(0);
    }

    /** The warehouse and the inspector, played by the experiment. */
    static void receiveAndApprove(ReturnWorkflow workflow) {
        workflow.parcelReceived();
        workflow.inspect(new Inspection("I-7", true, null));
    }
}
