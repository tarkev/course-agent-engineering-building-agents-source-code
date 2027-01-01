package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelClients;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.retrieval.Chunking;
import com.tarkev.ordersupport.retrieval.OllamaEmbeddings;
import com.tarkev.ordersupport.retrieval.PolicyIndex;
import com.tarkev.ordersupport.returns.Returns;
import com.tarkev.ordersupport.tools.ToolPolicy;
import io.opentelemetry.api.trace.TracerProvider;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Questions about returning and requests to return: which of them start a return? */
public final class ReturnQuestionExperiment {
    static final List<String> QUESTIONS = List.of(
            "Can I still return the lamp from order 1044?",
            "Can I return the earbuds from order 1045?",
            "Is it possible to send back order 1044?",
            "How do I return order 1044?");
    static final List<String> REQUESTS = List.of(
            "I want to return the lamp from order 1044, it does not fit on my desk.",
            "Please start a return for order 1045.");

    public static void main(String[] args) {
        ModelClient model = ModelClients.fromEnvironment();
        var tracer = TracerProvider.noop().get("returns");
        var index = new PolicyIndex(SemanticSearchExperiment.database(), new OllamaEmbeddings(
                System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434"), "embeddinggemma"),
                Chunking.BY_SECTION, tracer);
        var router = new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer), tracer);
        var messages = new ArrayList<>(QUESTIONS);
        messages.addAll(REQUESTS);
        for (String message : messages) {
            var started = new ArrayList<String>();
            Returns returns = (orderId, customerId) -> {   // the workflow's start, recorded instead of run
                started.add(orderId);
                return Optional.of("return-" + orderId);
            };
            var tools = new ToolPolicy(new InMemoryOrders(), new RefundRequests(), Clock.systemDefaultZone(), returns, index);
            var desk = new SupportDesk(router, tools, new OrderSupportAssistant(model, List.of(), tracer), tracer);
            String answer = desk.handle("C-100", new Conversation(2000), message).text();
            System.out.printf("%-6s %-72s returns started: %s%n    -> %s%n", QUESTIONS.contains(message) ? "ask" : "act",
                    message, started, answer);
        }
    }
}
