package com.tarkev.ordersupport;

import com.tarkev.ordersupport.agent.Deadline;
import com.tarkev.ordersupport.agent.RequestBudgets;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.context.Redaction;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.tools.ToolPolicy;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;

public final class SupportDesk {
    private final SupportRequestRouter router;
    private final ToolPolicy policy;
    private final OrderSupportAssistant assistant;
    private final Tracer tracer;

    public SupportDesk(SupportRequestRouter router, ToolPolicy policy, OrderSupportAssistant assistant, Tracer tracer) {
        this.router = router;
        this.policy = policy;
        this.assistant = assistant;
        this.tracer = tracer;
    }

    public OrderSupportAssistant.Answer handle(String customerId, Conversation conversation, String message) {
        Span span = tracer.spanBuilder("support.request").startSpan();
        try (Scope ignored = span.makeCurrent(); var deadline = Deadline.start(RequestBudgets.LONGEST)) {
            var redacted = Redaction.apply(message);
            span.setAttribute("context.redactions", redacted.removed());
            var route = router.route(redacted.text());
            span.setAttribute("routing.category", route.category().name());
            span.setAttribute("routing.source", route.source().name());
            var limits = RequestBudgets.forCategory(route.category());
            deadline.narrowTo(limits.maxDuration());
            span.setAttribute("budget.deadline_ms", limits.maxDuration().toMillis());
            var answer = assistant.answer(customerId, conversation, redacted.text(), policy.toolsFor(route), limits);
            // the model writes hand-overs of its own; only the answer says whether the customer was sent to a person
            span.setAttribute("answer.hands_over", answer.text().contains("support team"));
            return answer;
        } finally {
            span.end();
        }
    }
}
