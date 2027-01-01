package com.tarkev.ordersupport;

import com.tarkev.ordersupport.agent.Budget;
import com.tarkev.ordersupport.agent.DeliveryProblem;
import com.tarkev.ordersupport.agent.ExecutionBudget;
import com.tarkev.ordersupport.agent.FactsAnswer;
import com.tarkev.ordersupport.agent.WriteGuard;
import com.tarkev.ordersupport.context.ContextSize;
import com.tarkev.ordersupport.context.ConversationFocus;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.model.ContextOverflow;
import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.ModelUnavailable;
import com.tarkev.ordersupport.model.TokenEstimate;
import com.tarkev.ordersupport.model.ToolCall;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.tools.OrderStatusTool;
import com.tarkev.ordersupport.tools.Tool;
import com.tarkev.ordersupport.tools.ToolContext;
import com.tarkev.ordersupport.tools.ToolResult;
import com.tarkev.ordersupport.tools.ToolResults;
import com.tarkev.ordersupport.tools.ToolRunner;
import com.tarkev.ordersupport.tools.ToolSpec;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class OrderSupportAssistant {
    static final Prompt PROMPT = Prompt.load("assistant", 6);
    static final String INSTRUCTIONS = PROMPT.text();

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
    static final ExecutionBudget BUDGET = ExecutionBudget.DEFAULT;
    static final String STOPPED = "I could not finish this in one go. A member of the support team will reply about the rest.";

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
        return answer(customerId, conversation, question, offered, BUDGET);
    }

    public Answer answer(String customerId, Conversation conversation, String question, List<Tool> offered,
            ExecutionBudget limits) {
        Span span = tracer.spanBuilder("assistant.request").setAttribute("customer.id", customerId).startSpan();
        try (Scope ignored = span.makeCurrent()) {
            var context = new ToolContext(customerId, UUID.randomUUID().toString());
            span.setAttribute("request.id", context.requestId());
            span.setAttribute("tools.offered", offered.stream().map(tool -> tool.spec().name()).toList().toString());
            var history = conversation.historyFor(question);
            span.setAttribute("conversation.turns_sent", history.size() / 2);
            span.setAttribute("conversation.turns_dropped", conversation.turnCount() - history.size() / 2);
            var messages = new ArrayList<Message>();
            messages.add(Message.system(INSTRUCTIONS));
            messages.addAll(history);
            messages.add(Message.user(question));
            var toolResults = new ArrayList<String>();
            var effects = new ArrayList<String>();
            var focus = ConversationFocus.orderInFocus(question, history);
            if (focus.isPresent() && offered.stream().anyMatch(tool -> tool.spec().name().equals("get_order_status"))) {
                // the earlier turn says which order; only a fresh lookup says what is true of it now
                var lookup = new ToolCall("get_order_status", Map.of("orderId", focus.get()));
                span.setAttribute("context.order_in_focus", focus.get());
                ToolResult current = runner.run(lookup, offered, context);
                toolResults.add(current.content());
                messages.add(new Message("assistant", "", List.of(lookup), null));
                messages.add(Message.toolResult(lookup.name(), current.content()));
            }
            if (DeliveryProblem.described(question) && offered.stream().anyMatch(tool -> tool.spec().name().equals("search_policy"))) {
                // what a customer can do about a late or missing parcel is the policy's answer, and the model skipped
                // the search for these messages in every suite run (11.08): code makes it, after the order it names
                var named = ConversationFocus.orderIds(question);
                var calls = new ArrayList<ToolCall>();
                if (named.size() == 1) {
                    calls.add(new ToolCall("get_order_status", Map.of("orderId", named.getFirst())));
                }
                calls.add(new ToolCall("search_policy", Map.of("question", question)));
                span.setAttribute("context.policy_prefetched", true);
                for (ToolCall call : calls) {
                    ToolResult result = runner.run(call, offered, context);
                    toolResults.add(result.content());
                    messages.add(new Message("assistant", "", List.of(call), null));
                    messages.add(Message.toolResult(call.name(), result.content()));
                }
            }
            var budget = new Budget(limits);
            ModelClient.Reply reply = null;
            String stopReason = null;
            String proposal = null;
            loop:
            while (true) {
                var limit = budget.beforeStep();
                if (limit.isPresent()) {
                    stopReason = limit.get();
                    break;
                }
                Span stepSpan = tracer.spanBuilder("agent.step").setAttribute("agent.step", budget.steps() + 1).startSpan();
                try (Scope stepScope = stepSpan.makeCurrent()) {
                    reply = callModel(messages, offered);
                    budget.stepTaken(reply.promptTokens());
                    var calls = reply.message().toolCalls();
                    stepSpan.setAttribute("agent.decision",
                            calls.isEmpty() ? "answer" : calls.stream().map(ToolCall::name).toList().toString());
                    stepSpan.setAttribute("agent.reply_chars", reply.message().content().length());
                    if (calls.isEmpty()) {
                        break;
                    }
                    messages.add(reply.message());
                    for (ToolCall call : calls) {
                        boolean write = offered.stream().anyMatch(t -> t.spec().name().equals(call.name()) && t.sideEffects());
                        if (write) {
                            var needed = WriteGuard.confirmationNeeded(call, question);
                            if (needed.isPresent()) {
                                proposal = needed.get();
                                span.setAttribute("agent.proposed", call.name() + call.arguments());
                                break loop;
                            }
                        }
                        var refused = budget.admit(call, write);
                        if (refused.isPresent()) {
                            stopReason = refused.get();
                            break loop;
                        }
                        ToolResult result = runner.run(call, offered, context);
                        toolResults.add(result.content());
                        messages.add(Message.toolResult(call.name(), result.content()));
                        if (write) {
                            effects.add(ToolResults.messageOf(result));
                        }
                    }
                } finally {
                    stepSpan.end();
                }
            }
            span.setAttribute("agent.steps", budget.steps());
            span.setAttribute("budget.tool_calls", budget.toolCalls());
            span.setAttribute("budget.prompt_tokens", budget.promptTokens());
            if (proposal != null) {
                span.setAttribute("assistant.outcome", "needs_confirmation");
                String told = effects.isEmpty() ? proposal : String.join(" ", effects) + " " + proposal;
                conversation.record(question, told);
                return new Answer(told, span.getSpanContext().getTraceId());
            }
            if (stopReason != null) {
                span.setAttribute("budget.stop_reason", stopReason);
                var degraded = effects.isEmpty() ? degraded(question, offered, context, toolResults, limits) : Optional.<String>empty();
                if (degraded.isPresent()) {
                    span.setAttribute("assistant.outcome", "degraded");
                    conversation.record(question, degraded.get());
                    return new Answer(degraded.get(), span.getSpanContext().getTraceId());
                }
                span.setAttribute("assistant.outcome", "stopped");
                String told = effects.isEmpty() ? STOPPED
                        : String.join(" ", effects) + " A member of the support team will reply about anything else.";
                return new Answer(told, span.getSpanContext().getTraceId());
            }
            String text = reply.message().content();
            if (text.isBlank() && effects.isEmpty() && reply.stopReason().equals("unavailable")) {
                var degraded = degraded(question, offered, context, toolResults, limits);
                if (degraded.isPresent()) {
                    span.setAttribute("assistant.outcome", "degraded");
                    conversation.record(question, degraded.get());
                    return new Answer(degraded.get(), span.getSpanContext().getTraceId());
                }
            }
            if (text.isBlank() && !effects.isEmpty()) {
                text = String.join(" ", effects);
                span.setAttribute("assistant.answer_source", "tool_results");
            }
            var unbacked = AnswerCheck.unbackedFacts(text, question, toolResults);
            String outcome = reply.truncated() ? "truncated" : text.isBlank() ? "empty_answer"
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
            var size = ContextSize.of(request.messages(), request.tools());
            span.setAttribute("context.instructions_tokens", size.instructions());
            span.setAttribute("context.tools_tokens", size.tools());
            span.setAttribute("context.history_tokens", size.history());
            span.setAttribute("context.request_tokens", size.request());
            span.setAttribute("context.results_tokens", size.results());
            span.setAttribute("prompt.id", PROMPT.id());
            span.setAttribute("model.temperature", request.options().temperature());
            span.setAttribute("model.max_output_tokens", request.options().maxOutputTokens());
            ModelClient.Reply reply = model.chat(request);
            span.setAttribute("model.name", reply.model());
            span.setAttribute("model.prompt_tokens", reply.promptTokens());
            span.setAttribute("model.output_tokens", reply.outputTokens());
            span.setAttribute("model.tool_calls", reply.message().toolCalls().size());
            span.setAttribute("model.stop_reason", reply.stopReason());
            return reply;
        } catch (ModelUnavailable e) {
            // no reply, no tool call: the loop reports what the tools did, or hands over
            span.recordException(e);
            span.setStatus(StatusCode.ERROR);
            span.setAttribute("model.stop_reason", "unavailable");
            span.setAttribute("model.unavailable_reason", e.reason());
            return new ModelClient.Reply(Message.assistant(""), "none", 0, 0, "unavailable", 0);
        } catch (RuntimeException e) {
            span.recordException(e);
            span.setStatus(StatusCode.ERROR);
            throw e;
        } finally {
            span.end();
        }
    }

    /**
     * The ladder below the model, for read-only routes: an answer from this request's read results, written by code.
     * If there are none, code makes the one read the message calls for: the order it names, or the list.
     * A request type that may write gets none, even when a fallback route offered it read tools only: its customer
     * asked for an action, and a person takes it over.
     */
    private Optional<String> degraded(String question, List<Tool> offered, ToolContext context, List<String> toolResults,
            ExecutionBudget limits) {
        if (limits.maxWrites() > 0 || offered.stream().anyMatch(Tool::sideEffects)) {
            return Optional.empty();
        }
        var facts = new ArrayList<>(toolResults);
        var named = ConversationFocus.orderIds(question);
        var names = offered.stream().map(tool -> tool.spec().name()).toList();
        if (facts.isEmpty() && named.size() == 1 && names.contains("get_order_status")) {
            facts.add(runner.run(new ToolCall("get_order_status", Map.of("orderId", named.getFirst())), offered, context)
                    .content());
        } else if (facts.isEmpty() && named.isEmpty() && names.contains("list_orders")) {
            facts.add(runner.run(new ToolCall("list_orders", Map.of()), offered, context).content());
        }
        return FactsAnswer.from(facts);
    }
}
