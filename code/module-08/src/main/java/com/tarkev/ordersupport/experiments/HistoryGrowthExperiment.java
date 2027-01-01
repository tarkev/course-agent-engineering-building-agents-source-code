package com.tarkev.ordersupport.experiments;

import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityOptions;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.worker.WorkerFactory;
import io.temporal.worker.WorkerFactoryOptions;
import io.temporal.workflow.Async;
import io.temporal.workflow.ChildWorkflowOptions;
import io.temporal.workflow.Promise;
import io.temporal.workflow.QueryMethod;
import io.temporal.workflow.Workflow;
import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * How an event history grows: a flow that checks something and waits, over and over (a daily tracking check, a
 * reminder), with and without continue-as-new; and a return with many items, inline or as child workflows.
 */
public final class HistoryGrowthExperiment {
    static final String QUEUE = "experiments-history";

    @ActivityInterface
    public interface Tracking {
        boolean parcelSeen(int check);
    }

    @WorkflowInterface
    public interface PollingFlow {
        @WorkflowMethod
        int run(int checks, int continueEvery, boolean wait);

        @QueryMethod
        int done();
    }

    public static class PollingFlowImpl implements PollingFlow {
        private final Tracking tracking = Workflow.newActivityStub(Tracking.class,
                ActivityOptions.newBuilder().setStartToCloseTimeout(Duration.ofSeconds(5)).build());
        private int done;

        @Override
        public int run(int checks, int continueEvery, boolean wait) {
            for (int i = 1; i <= checks; i++) {
                tracking.parcelSeen(i);
                if (wait) {
                    Workflow.sleep(Duration.ofMillis(1));   // a day in production; about a second on the dev server
                }
                done = i;
                if (continueEvery > 0 && i % continueEvery == 0 && i < checks) {
                    // a fresh run with an empty history carries on where this one stopped
                    Workflow.continueAsNew(checks - i, continueEvery, wait);
                }
            }
            return done;
        }

        @Override
        public int done() {
            return done;
        }
    }

    @WorkflowInterface
    public interface ItemInspection {
        @WorkflowMethod
        boolean run(int item, int steps);
    }

    public static class ItemInspectionImpl implements ItemInspection {
        private final Tracking tracking = Workflow.newActivityStub(Tracking.class,
                ActivityOptions.newBuilder().setStartToCloseTimeout(Duration.ofSeconds(5)).build());

        @Override
        public boolean run(int item, int steps) {
            for (int i = 0; i < steps; i++) {
                tracking.parcelSeen(item * 100 + i);
            }
            return true;
        }
    }

    @WorkflowInterface
    public interface MultiItemReturn {
        @WorkflowMethod
        int run(int items, int steps, boolean children);
    }

    public static class MultiItemReturnImpl implements MultiItemReturn {
        private final Tracking tracking = Workflow.newActivityStub(Tracking.class,
                ActivityOptions.newBuilder().setStartToCloseTimeout(Duration.ofSeconds(5)).build());

        @Override
        public int run(int items, int steps, boolean children) {
            List<Promise<Boolean>> results = new ArrayList<>();
            for (int item = 0; item < items; item++) {
                if (children) {
                    var child = Workflow.newChildWorkflowStub(ItemInspection.class, ChildWorkflowOptions.newBuilder()
                            .setWorkflowId(Workflow.getInfo().getWorkflowId() + "-item-" + item).build());
                    results.add(Async.function(child::run, item, steps));
                } else {
                    for (int i = 0; i < steps; i++) {
                        tracking.parcelSeen(item * 100 + i);
                    }
                }
            }
            Promise.allOf(results).get();
            return items;
        }
    }

    public static void main(String[] args) throws Exception {
        var client = WorkflowClient.newInstance(WorkflowServiceStubs.newLocalServiceStubs());
        var factory = WorkerFactory.newInstance(client);
        var worker = factory.newWorker(QUEUE);
        worker.registerWorkflowImplementationTypes(PollingFlowImpl.class, ItemInspectionImpl.class, MultiItemReturnImpl.class);
        worker.registerActivitiesImplementations((Tracking) check -> false);
        factory.start();
        String run = Long.toString(System.currentTimeMillis(), 36);

        for (boolean children : new boolean[] {false, true}) {
            String id = "multi-item-" + children + "-" + run;
            WorkflowClient.start(client.newWorkflowStub(MultiItemReturn.class, options(id))::run, 20, 5, children);
            client.newUntypedWorkflowStub(id).getResult(Integer.class);
            System.out.printf("20 items x 5 checks, %s: parent history %,d events%s%n", children ? "child workflows" : "inline",
                    client.fetchHistory(id).getHistory().getEventsCount(), children
                            ? ", each child " + client.fetchHistory(id + "-item-0").getHistory().getEventsCount() : "");
        }
        List<String> ids = new ArrayList<>();
        // checks, continue-as-new every (0: never), a timer between checks (1: yes)
        for (int[] c : new int[][] {{20, 0, 1}, {1_000, 0, 0}, {5_000, 0, 0}, {5_000, 1_000, 0}}) {
            String id = "polling-" + c[0] + "-" + c[1] + "-" + c[2] + "-" + run;
            long started = System.nanoTime();
            WorkflowClient.start(client.newWorkflowStub(PollingFlow.class, options(id))::run, c[0], c[1], c[2] == 1);
            client.newUntypedWorkflowStub(id).getResult(Integer.class);
            var history = client.fetchHistory(id).getHistory();
            System.out.printf("%,5d checks, %-13s, continue-as-new %-11s: %,7d ms; last run's history %,6d events, %,9d bytes%n",
                    c[0], c[2] == 1 ? "a timer each" : "no timers", c[1] == 0 ? "never" : "every " + c[1],
                    (System.nanoTime() - started) / 1_000_000, history.getEventsCount(), history.getSerializedSize());
            ids.add(id);
        }
        factory.shutdownNow();
        factory.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS);

        // a worker that caches nothing replays the whole history to answer a query: the cost after every restart
        var cold = WorkerFactory.newInstance(client, WorkerFactoryOptions.newBuilder().setWorkflowCacheSize(0).build());
        cold.newWorker(QUEUE).registerWorkflowImplementationTypes(PollingFlowImpl.class);
        cold.start();
        for (String id : ids) {
            for (int attempt = 1; attempt <= 2; attempt++) {
                long started = System.nanoTime();
                client.newWorkflowStub(PollingFlow.class, id).done();
                System.out.printf("cold worker, query %d on %s: %,d ms%n", attempt, id.substring(0, id.lastIndexOf('-')),
                        (System.nanoTime() - started) / 1_000_000);
            }
        }
        cold.shutdownNow();
        System.exit(0);
    }

    static WorkflowOptions options(String id) {
        return WorkflowOptions.newBuilder().setWorkflowId(id).setTaskQueue(QUEUE).build();
    }
}
