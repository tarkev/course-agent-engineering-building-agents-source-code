package com.tarkev.ordersupport;

import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.context.ContextLog;
import com.tarkev.ordersupport.context.ContextView;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.orders.DelayedOrderStore;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.OrderStore;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.tools.CancelOrderTool;
import com.tarkev.ordersupport.tools.ListOrdersTool;
import com.tarkev.ordersupport.tools.OrderStatusTool;
import com.tarkev.ordersupport.tools.RequestRefundTool;
import com.tarkev.ordersupport.tools.Tool;
import com.tarkev.ordersupport.tools.ToolPolicy;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

public final class Main {
    public static void main(String[] args) throws IOException {
        try (var openTelemetry = Tracing.start("order-support-assistant")) {
            var tracer = openTelemetry.getTracer("order-support");
            var contextLog = new ContextLog(100);
            var model = contextLog.recording(new OllamaModelClient(env("OLLAMA_BASE_URL", "http://localhost:11434"),
                    env("OLLAMA_MODEL", "gemma4:e2b"), Integer.parseInt(env("OLLAMA_NUM_CTX", "8192"))));
            OrderStore orders = new InMemoryOrders();
            long delayMillis = Long.parseLong(env("ORDER_STORE_DELAY_MS", "0"));
            if (delayMillis > 0) {
                orders = new DelayedOrderStore(orders, Duration.ofMillis(delayMillis));
            }
            var policy = new ToolPolicy(orders, new RefundRequests(), Clock.systemDefaultZone());
            var router = new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer), tracer);
            var assistant = new OrderSupportAssistant(model,
                    List.of(new OrderStatusTool(orders), new ListOrdersTool(orders)), tracer);
            var desk = new SupportDesk(router, policy, assistant, tracer);
            var conversation = new Conversation(OrderSupportAssistant.HISTORY_TOKEN_BUDGET);
            if (args.length > 0) {
                print(desk.handle("C-100", conversation, String.join(" ", args)));
                return;
            }
            var input = new BufferedReader(new InputStreamReader(System.in));
            String lastTrace = null;
            for (String line = input.readLine(); line != null; line = input.readLine()) {
                if (line.strip().equals("/context")) {
                    System.out.print(lastTrace == null ? "No request yet.\n" : ContextView.render(contextLog.callsOf(lastTrace)));
                } else if (!line.isBlank()) {
                    var answer = desk.handle("C-100", conversation, line);
                    print(answer);
                    lastTrace = answer.traceId();
                }
            }
        }
    }

    static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static void print(OrderSupportAssistant.Answer answer) {
        System.out.println(answer.text());
        System.out.println("trace " + answer.traceId());
    }
}
