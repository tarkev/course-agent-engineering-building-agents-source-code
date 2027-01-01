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
import com.tarkev.ordersupport.tools.Tool;
import com.tarkev.ordersupport.tools.ToolContext;
import com.tarkev.ordersupport.tools.ToolResult;
import com.tarkev.ordersupport.tools.ToolRunner;
import com.tarkev.ordersupport.tools.ToolSpec;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class OrderSupportAssistant {
    static final String INSTRUCTIONS = Prompt.load("assistant", 4).text();

    public record Answer(String text, String traceId) {
    }

    private final ModelClient model;
    private final Tracer tracer;
    static final String TOO_LONG = "That message is too long for me to read in one go. "
            + "A member of the support team will reply to you directly.";
    static final int HISTORY_TOKEN_BUDGET = 2000;
    static final String HANDOVER = "I couldn't confirm that from our records. "
            + "A member of the support team will reply to you directly.";
    private final List<Tool> tools;
    private final ToolRunner runner;

    public OrderSupportAssistant(ModelClient model, List<Tool> tools, Tracer tracer) {
        this.model = model;
        this.tools = List.copyOf(tools);
        this.tracer = tracer;
        this.runner = new ToolRunner(tracer);
    }

    public Answer answer(String customerId, String question) {
        return answer(customerId, new Conversation(HISTORY_TOKEN_BUDGET), question);
    }

    public Answer answer(String customerId, Conversation conversation, String question) {
        return answer(customerId, conversation, question, tools);
    }

    public Answer answer(String customerId, Conversation conversation, String question, List<Tool> offered) {
        Span span = tracer.spanBuilder("assistant.request").setAttribute("customer.id", customerId).startSpan();
        try (Scope ignored = span.makeCurrent()) {
            var context = new ToolContext(customerId, UUID.randomUUID().toString());
            span.setAttribute("request.id", context.requestId());
            span.setAttribute("tools.offered", offered.stream().map(tool -> tool.spec().name()).toList().toString());
            var history = conversation.recentTurns();
            span.setAttribute("conversation.turns_sent", history.size() / 2);
            span.setAttribute("conversation.turns_dropped", conversation.turnCount() - history.size() / 2);
            var messages = new ArrayList<Message>();
            messages.add(Message.system(INSTRUCTIONS));
            messages.addAll(history);
            messages.add(Message.user(question));
            var toolResults = new ArrayList<String>();
            ModelClient.Reply reply = callModel(messages, offered);
            if (!reply.message().toolCalls().isEmpty()) {
                messages.add(reply.message());
                for (ToolCall call : reply.message().toolCalls()) {
                    ToolResult result = runner.run(call, offered, context);
                    toolResults.add(result.content());
                    messages.add(Message.toolResult(call.name(), result.content()));
                }
                reply = callModel(messages, offered);
            }
            String text = reply.message().content();
            boolean needsMoreSteps = !reply.message().toolCalls().isEmpty() || text.isBlank();
            var unbacked = AnswerCheck.unbackedFacts(text, question, toolResults);
            String outcome = reply.truncated() ? "truncated" : needsMoreSteps ? "needs_more_steps"
                    : unbacked.isEmpty() ? "answered" : "unbacked_facts";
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

    private ModelClient.Reply callModel(List<Message> messages, List<Tool> offered) {
        Span span = tracer.spanBuilder("model.call").startSpan();
        try (Scope ignored = span.makeCurrent()) {
            List<ToolSpec> specs = offered.stream().map(Tool::spec).toList();
            var request = ModelRequest.of(messages, specs, GenerationOptions.ANSWER);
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
}
