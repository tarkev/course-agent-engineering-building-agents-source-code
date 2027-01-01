package com.tarkev.ordersupport.service;

import com.tarkev.ordersupport.orders.OrderStore;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.returns.InMemoryCarrier;
import com.tarkev.ordersupport.returns.LoggedNotifications;
import com.tarkev.ordersupport.returns.ReturnActivities;
import com.tarkev.ordersupport.returns.ReturnActivitiesImpl;
import com.tarkev.ordersupport.returns.ReturnWorkflow;
import com.tarkev.ordersupport.returns.ReturnWorkflowImpl;
import com.tarkev.ordersupport.returns.Returns;
import com.tarkev.ordersupport.returns.TemporalReturns;
import io.opentelemetry.api.trace.Tracer;
import io.temporal.client.WorkflowClient;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.serviceclient.WorkflowServiceStubsOptions;
import io.temporal.worker.WorkerFactory;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The return flow's edge: the connection to Temporal, the worker, and the stand-ins for the carrier and the mail. */
@Configuration
@ConditionalOnProperty(name = "assistant.returns.enabled", havingValue = "true", matchIfMissing = true)
class ReturnsConfiguration {
    private static final Logger LOG = LoggerFactory.getLogger(ReturnsConfiguration.class);

    @Bean(destroyMethod = "shutdown")
    WorkflowServiceStubs workflowServiceStubs(AssistantProperties properties) {
        return WorkflowServiceStubs.newServiceStubs(WorkflowServiceStubsOptions.newBuilder()
                .setTarget(properties.temporalTarget()).build());
    }

    @Bean
    WorkflowClient workflowClient(WorkflowServiceStubs stubs) {
        return WorkflowClient.newInstance(stubs);
    }

    @Bean
    Returns returns(WorkflowClient client) {
        return new TemporalReturns(client);
    }

    @Bean(destroyMethod = "shutdown")
    WorkerFactory returnWorker(WorkflowClient client, ReturnActivities activities) {
        var factory = WorkerFactory.newInstance(client);
        var worker = factory.newWorker(ReturnWorkflow.TASK_QUEUE);
        worker.registerWorkflowImplementationTypes(ReturnWorkflowImpl.class);
        worker.registerActivitiesImplementations(activities);
        // started in the background: without Temporal the assistant still answers everything except returns
        Thread.ofVirtual().name("return-worker-start").start(() -> startWhenReachable(factory));
        return factory;
    }

    static void startWhenReachable(WorkerFactory factory) {
        while (!factory.isStarted() && !factory.isShutdown()) {
            try {
                factory.start();
                LOG.info("return worker started");
            } catch (RuntimeException e) {
                LOG.warn("Temporal unreachable, return worker not started, retrying in 10 s: {}", e.getMessage());
                try {
                    Thread.sleep(Duration.ofSeconds(10));
                } catch (InterruptedException interrupted) {
                    return;
                }
            }
        }
    }

    @Bean
    ReturnActivities returnActivities(OrderStore orders, RefundRequests refunds, Tracer tracer) {
        return new ReturnActivitiesImpl(new InMemoryCarrier(), orders, refunds, new LoggedNotifications(), tracer);
    }
}
