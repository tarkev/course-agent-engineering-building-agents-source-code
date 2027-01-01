package com.tarkev.ordersupport.service;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.context.ContextLog;
import com.tarkev.ordersupport.model.LangChain4jModelClient;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.model.ResilientModelClient;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.OrderStore;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.retrieval.PolicyIndex;
import com.tarkev.ordersupport.returns.Returns;
import com.tarkev.ordersupport.tools.ToolPolicy;
import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Tracer;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The one place that builds the assistant: the core stays plain Java, constructed here as it was in Main. */
@Configuration
@EnableConfigurationProperties(AssistantProperties.class)
class AssistantConfiguration {
    @Bean
    Tracer tracer(OpenTelemetry openTelemetry) {
        return openTelemetry.getTracer("order-support");
    }

    @Bean
    ContextLog contextLog(AssistantProperties properties) {
        return new ContextLog(properties.contextLogRequests());
    }

    @Bean
    ModelClient modelClient(AssistantProperties properties, ContextLog contextLog) {
        var ollama = new LangChain4jModelClient(properties.ollamaBaseUrl(), properties.model(), properties.numCtx());
        return contextLog.recording(new ResilientModelClient(ollama, properties.modelTimeout(), properties.modelAttempts()));
    }

    @Bean
    OrderStore orderStore() {
        return new InMemoryOrders();
    }

    @Bean
    RefundRequests refundRequests(AssistantProperties properties) {
        // a journal on disk keeps the one-refund-per-order key across a crash (Incident Drill 1, 8.09)
        String journal = properties.refundJournal();
        return journal == null || journal.isBlank() ? new RefundRequests() : new RefundRequests(Path.of(journal));
    }

    @Bean
    SupportDesk supportDesk(ModelClient model, OrderStore orders, RefundRequests refunds, Tracer tracer,
            ObjectProvider<Returns> returns, ObjectProvider<PolicyIndex> policies) {
        var router = new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer), tracer);
        var policy = new ToolPolicy(orders, refunds, Clock.systemDefaultZone(), returns.getIfAvailable(() -> Returns.NONE),
                policies.getIfAvailable());
        return new SupportDesk(router, policy, new OrderSupportAssistant(model, List.of(), tracer), tracer);
    }

    @Bean
    Conversations conversations(AssistantProperties properties, JdbcClient jdbc, Tracer tracer) {
        return new Conversations(jdbc, properties.historyTokenBudget(), tracer);
    }

    @Bean
    SpanMetrics spanMetrics(MeterRegistry registry) {
        return new SpanMetrics(registry);
    }

    @Bean
    RequestDimensions requestDimensions() {
        return new RequestDimensions();
    }
}
