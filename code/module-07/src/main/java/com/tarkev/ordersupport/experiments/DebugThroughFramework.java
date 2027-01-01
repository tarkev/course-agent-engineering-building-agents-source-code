package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.tools.ToolContext;
import com.tarkev.ordersupport.tools.ToolPolicy;
import dev.langchain4j.model.chat.listener.ChatModelErrorContext;
import dev.langchain4j.model.chat.listener.ChatModelListener;
import dev.langchain4j.model.chat.listener.ChatModelRequestContext;
import dev.langchain4j.model.chat.listener.ChatModelResponseContext;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.service.AiServices;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SpanProcessor;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/** One bad run inside a LangChain4j AI service, traced three ways, next to the same request in the project's loop. */
public final class DebugThroughFramework {
    static final String MESSAGE = "I want a refund for order 1044.";

    /** Spans for the model calls the framework makes: started on request, ended on response or error. */
    static final class TracingListener implements ChatModelListener {
        private final Tracer tracer;

        TracingListener(Tracer tracer) {
            this.tracer = tracer;
        }

        @Override
        public void onRequest(ChatModelRequestContext context) {
            Span span = tracer.spanBuilder("model.call").startSpan();
            span.setAttribute("context.messages", context.chatRequest().messages().size());
            span.setAttribute("tools.offered", context.chatRequest().toolSpecifications().stream()
                    .map(tool -> tool.name()).toList().toString());
            context.attributes().put("span", span);
        }

        @Override
        public void onResponse(ChatModelResponseContext context) {
            Span span = (Span) context.attributes().get("span");
            var message = context.chatResponse().aiMessage();
            span.setAttribute("agent.decision", message.hasToolExecutionRequests() ? message.toolExecutionRequests().stream()
                    .map(call -> call.name() + call.arguments()).toList().toString() : "answer");
            span.setAttribute("model.output_tokens", context.chatResponse().tokenUsage().outputTokenCount());
            span.end();
        }

        @Override
        public void onError(ChatModelErrorContext context) {
            Span span = (Span) context.attributes().get("span");
            span.recordException(context.error());
            span.end();
        }
    }

    public static void main(String[] args) {
        var spans = new ArrayList<SpanData>();
        SpanProcessor collect = new SpanProcessor() {
            public void onStart(Context parent, ReadWriteSpan span) {
            }

            public boolean isStartRequired() {
                return false;
            }

            public void onEnd(ReadableSpan span) {
                spans.add(span.toSpanData());
            }

            public boolean isEndRequired() {
                return true;
            }
        };
        try (var provider = SdkTracerProvider.builder().addSpanProcessor(collect).build()) {
            Tracer tracer = provider.get("debug");
            var ollama = new OllamaModelClient("http://localhost:11434", "gemma4:e2b", 8192);
            var router = new SupportRequestRouter(new ModelClassifier(ollama, Prompt.load("classify-json", 1), tracer), tracer);
            String instructions = Prompt.load("assistant", 4).text();
            for (String variant : List.of("AI service, nothing added", "AI service, request logging", "AI service, listener and tool hooks",
                    "project loop")) {
                spans.clear();
                var orders = new InMemoryOrders();
                var refunds = new RefundRequests();
                var policy = new ToolPolicy(orders, refunds, Clock.systemDefaultZone());
                String answer;
                if (variant.equals("project loop")) {
                    answer = new SupportDesk(router, policy, new OrderSupportAssistant(ollama, List.of(), tracer), tracer)
                            .handle("C-100", new Conversation(2000), MESSAGE).text();
                } else {
                    Span request = tracer.spanBuilder("assistant.request").startSpan();
                    try (var ignored = request.makeCurrent()) {
                        var offered = policy.toolsFor(router.route(MESSAGE));
                        var context = new ToolContext("C-100", UUID.randomUUID().toString());
                        var model = OllamaChatModel.builder().baseUrl("http://localhost:11434").modelName("gemma4:e2b")
                                .think(false).numCtx(8192).temperature(0.0).numPredict(400);
                        var builder = AiServices.builder(ToolsExperiment.Assistant.class).systemMessage(instructions)
                                .tools(new ToolsExperiment.RefundTool(offered, context)).maxToolCallingRoundTrips(4);
                        if (variant.endsWith("logging")) {
                            model.logRequests(true).logResponses(true);
                        }
                        if (variant.endsWith("hooks")) {
                            model.listeners(List.of(new TracingListener(tracer)));
                            Map<String, Span> open = new ConcurrentHashMap<>();
                            builder.beforeToolExecution(before -> open.put(before.request().id(), tracer.spanBuilder("tool.call")
                                    .setAttribute("tool.name", before.request().name())
                                    .setAttribute("tool.arguments", before.request().arguments()).startSpan()));
                            builder.afterToolExecution(execution -> {
                                Span span = open.remove(execution.request().id());
                                span.setAttribute("tool.result", execution.result());
                                span.end();
                            });
                        }
                        answer = builder.chatModel(model.build()).build().answer(MESSAGE);
                    } finally {
                        request.end();
                    }
                }
                System.out.printf("%s: refunds %s, answer: %s%n", variant, refunds.all().stream()
                        .map(r -> r.orderId() + " " + r.amountCents()).toList(), answer);
                print(spans);
                System.out.println();
            }
        }
    }

    /** The trace as a tree, with the attributes that answer "why was this refund made?". */
    static void print(List<SpanData> spans) {
        var byParent = spans.stream().collect(Collectors.groupingBy(SpanData::getParentSpanId));
        spans.stream().filter(s -> !s.getParentSpanContext().isValid()).forEach(root -> print(root, byParent, 1));
    }

    static void print(SpanData span, Map<String, List<SpanData>> byParent, int depth) {
        var shown = span.getAttributes().asMap().entrySet().stream()
                .filter(e -> List.of("routing.category", "assistant.outcome", "agent.proposed", "agent.decision", "tool.name",
                        "tool.arguments", "tool.outcome", "tool.result", "tools.offered").contains(e.getKey().getKey()))
                .map(e -> e.getKey().getKey() + "=" + e.getValue()).collect(Collectors.joining("  "));
        System.out.printf("%s%-18s %s%n", "  ".repeat(depth), span.getName(), shown);
        byParent.getOrDefault(span.getSpanId(), List.of()).stream().sorted(Comparator.comparing(SpanData::getStartEpochNanos))
                .forEach(child -> print(child, byParent, depth + 1));
    }
}
