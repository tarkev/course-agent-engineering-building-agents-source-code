package com.tarkev.ordersupport.service;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.agent.RequestBudgets;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.context.ContextLog;
import com.tarkev.ordersupport.model.FallbackModelClient;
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
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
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
        ModelClient primary = new ResilientModelClient(new LangChain4jModelClient(properties.ollamaBaseUrl(),
                properties.model(), properties.numCtx()), properties.modelTimeout(), properties.modelAttempts());
        if (properties.fallbackModel() == null || properties.fallbackModel().isBlank()) {
            return contextLog.recording(primary);
        }
        // a second provider: its own endpoint and model, the same context size, timeout and attempts (13.03)
        ModelClient fallback = new ResilientModelClient(new LangChain4jModelClient(properties.fallbackBaseUrl(),
                properties.fallbackModel(), properties.numCtx()), properties.modelTimeout(), properties.modelAttempts());
        // the fallback has not passed the release gate (11.08): like a keyword route (3.07), it may not write
        return contextLog.recording(new FallbackModelClient(primary, fallback,
                request -> request.tools().stream().noneMatch(tool -> WRITE_TOOLS.contains(tool.name())), 3,
                Duration.ofSeconds(30), Clock.systemUTC()));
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

    @Bean
    MessageRequests messageRequests(JdbcClient jdbc) {
        // an attempt older than the longest request deadline, with margin, was left by an instance that died
        return new MessageRequests(jdbc, RequestBudgets.LONGEST.multipliedBy(2));
    }

    @Bean
    Admission admission(AssistantProperties properties, MeterRegistry registry) {
        var admission = new Admission(properties.maxConcurrentRequests(), properties.admissionWait());
        registry.gauge("assistant.admission.waiting", admission, Admission::waiting);
        registry.gauge("assistant.admission.running", admission, Admission::running);
        return admission;
    }

    @Bean
    AdmissionFilter admissionFilter(Admission admission, MeterRegistry registry) {
        return new AdmissionFilter(admission, registry.counter("assistant.admission.refused"));
    }

    static final Set<String> WRITE_TOOLS = Set.of("cancel_order", "request_refund");

    @Bean
    CallerTokens callerTokens(AssistantProperties properties) {
        return new CallerTokens(properties.callerKeys(), Clock.systemUTC());
    }

    @Bean
    FilterRegistrationBean<CallerAuthentication> callerAuthentication(CallerTokens tokens) {
        var registration = new FilterRegistrationBean<>(new CallerAuthentication(tokens));
        // after the HTTP observation filter, so a refused call is a span with its status; before admission (13.02)
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }

    @Bean
    AuditTrail auditTrail(JdbcClient jdbc) {
        return new AuditTrail(jdbc);
    }
}
