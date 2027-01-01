package com.tarkev.ordersupport;

import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ToolCall;
import com.tarkev.ordersupport.tools.OrderStatusTool;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import java.util.ArrayList;
import java.util.List;

public final class OrderSupportAssistant {
    static final String INSTRUCTIONS = """
            You answer one customer's questions about their orders in an online shop.
            Use the get_order_status tool to look up an order. Never guess a status or a date.
            If the question is not about an order's status, say you can only help with order status.
            """;

    public record Answer(String text, String traceId) {
    }

    private final ModelClient model;
    private final OrderStatusTool orderStatus;
    private final Tracer tracer;

    public OrderSupportAssistant(ModelClient model, OrderStatusTool orderStatus, Tracer tracer) {
        this.model = model;
        this.orderStatus = orderStatus;
        this.tracer = tracer;
    }

    public Answer answer(String customerId, String question) {
        Span span = tracer.spanBuilder("assistant.request").setAttribute("customer.id", customerId).startSpan();
        try (Scope ignored = span.makeCurrent()) {
            var messages = new ArrayList<>(List.of(Message.system(INSTRUCTIONS), Message.user(question)));
            ModelClient.Reply reply = callModel(messages);
            if (!reply.message().toolCalls().isEmpty()) {
                messages.add(reply.message());
                for (ToolCall call : reply.message().toolCalls()) {
                    messages.add(Message.toolResult(call.name(), runTool(customerId, call)));
                }
                reply = callModel(messages);
            }
            return new Answer(reply.message().content(), span.getSpanContext().getTraceId());
        } finally {
            span.end();
        }
    }

    private ModelClient.Reply callModel(List<Message> messages) {
        Span span = tracer.spanBuilder("model.call").startSpan();
        try (Scope ignored = span.makeCurrent()) {
            ModelClient.Reply reply = model.chat(messages, List.of(OrderStatusTool.SPEC));
            span.setAttribute("model.name", reply.model());
            span.setAttribute("model.prompt_tokens", reply.promptTokens());
            span.setAttribute("model.output_tokens", reply.outputTokens());
            span.setAttribute("model.tool_calls", reply.message().toolCalls().size());
            return reply;
        } catch (RuntimeException e) {
            span.recordException(e);
            span.setStatus(StatusCode.ERROR);
            throw e;
        } finally {
            span.end();
        }
    }

    private String runTool(String customerId, ToolCall call) {
        Span span = tracer.spanBuilder("tool.call").setAttribute("tool.name", call.name())
                .setAttribute("tool.arguments", call.arguments().toString()).startSpan();
        try (Scope ignored = span.makeCurrent()) {
            if (!call.name().equals(OrderStatusTool.SPEC.name())) {
                span.setAttribute("tool.outcome", "unknown_tool");
                return "There is no tool named " + call.name() + ".";
            }
            OrderStatusTool.Result result = orderStatus.execute(customerId, call.arguments());
            span.setAttribute("tool.outcome", result.outcome());
            return result.text();
        } finally {
            span.end();
        }
    }
}
