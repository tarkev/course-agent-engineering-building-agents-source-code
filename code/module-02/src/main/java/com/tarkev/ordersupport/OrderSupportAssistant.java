package com.tarkev.ordersupport;

import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.model.ContextOverflow;
import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.TokenEstimate;
import com.tarkev.ordersupport.model.ToolCall;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.tools.OrderStatusTool;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import java.util.ArrayList;
import java.util.List;

public final class OrderSupportAssistant {
    static final String INSTRUCTIONS = Prompt.load("assistant", 2).text();

    public record Answer(String text, String traceId) {
    }

    private final ModelClient model;
    private final OrderStatusTool orderStatus;
    private final Tracer tracer;
    static final String TOO_LONG = "That message is too long for me to read in one go. "
            + "A member of the support team will reply to you directly.";
    static final int HISTORY_TOKEN_BUDGET = 2000;
    static final String HANDOVER = "I couldn't confirm that from our records. "
            + "A member of the support team will reply to you directly.";

    public OrderSupportAssistant(ModelClient model, OrderStatusTool orderStatus, Tracer tracer) {
        this.model = model;
        this.orderStatus = orderStatus;
        this.tracer = tracer;
    }

    public Answer answer(String customerId, String question) {
        return answer(customerId, new Conversation(HISTORY_TOKEN_BUDGET), question);
    }

    public Answer answer(String customerId, Conversation conversation, String question) {
        Span span = tracer.spanBuilder("assistant.request").setAttribute("customer.id", customerId).startSpan();
        try (Scope ignored = span.makeCurrent()) {
            var history = conversation.recentTurns();
            span.setAttribute("conversation.turns_sent", history.size() / 2);
            span.setAttribute("conversation.turns_dropped", conversation.turnCount() - history.size() / 2);
            var messages = new ArrayList<Message>();
            messages.add(Message.system(INSTRUCTIONS));
            messages.addAll(history);
            messages.add(Message.user(question));
            var toolResults = new ArrayList<String>();
            ModelClient.Reply reply = callModel(messages);
            if (!reply.message().toolCalls().isEmpty()) {
                messages.add(reply.message());
                for (ToolCall call : reply.message().toolCalls()) {
                    String result = runTool(customerId, call);
                    toolResults.add(result);
                    messages.add(Message.toolResult(call.name(), result));
                }
                reply = callModel(messages);
            }
            String text = reply.message().content();
            var unbacked = AnswerCheck.unbackedFacts(text, question, toolResults);
            String outcome = reply.truncated() ? "truncated" : unbacked.isEmpty() ? "answered" : "unbacked_facts";
            span.setAttribute("assistant.outcome", outcome);
            if (!unbacked.isEmpty()) {
                span.setAttribute("assistant.unbacked_facts", String.join(",", unbacked));
            }
            if (!outcome.equals("answered")) {
                return new Answer(HANDOVER, span.getSpanContext().getTraceId());
            }
            conversation.record(question, text);
            return new Answer(text, span.getSpanContext().getTraceId());
        } catch (ContextOverflow e) {
            span.setAttribute("assistant.outcome", "context_overflow");
            return new Answer(TOO_LONG, span.getSpanContext().getTraceId());
        } finally {
            span.end();
        }
    }

    private ModelClient.Reply callModel(List<Message> messages) {
        Span span = tracer.spanBuilder("model.call").startSpan();
        try (Scope ignored = span.makeCurrent()) {
            var request = ModelRequest.of(messages, List.of(OrderStatusTool.SPEC), GenerationOptions.ANSWER);
            span.setAttribute("model.prompt_tokens_estimate", TokenEstimate.of(request.messages(), request.tools()));
            span.setAttribute("model.temperature", request.options().temperature());
            span.setAttribute("model.max_output_tokens", request.options().maxOutputTokens());
            ModelClient.Reply reply = model.chat(request);
            span.setAttribute("model.name", reply.model());
            span.setAttribute("model.prompt_tokens", reply.promptTokens());
            span.setAttribute("model.output_tokens", reply.outputTokens());
            span.setAttribute("model.tool_calls", reply.message().toolCalls().size());
            span.setAttribute("model.stop_reason", reply.stopReason());
            span.setAttribute("model.load_ms", reply.loadMillis());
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
