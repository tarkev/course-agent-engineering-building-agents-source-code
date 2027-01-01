package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.model.ToolCall;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.tools.ListOrdersTool;
import com.tarkev.ordersupport.tools.OrderStatusTool;
import com.tarkev.ordersupport.tools.Tool;
import com.tarkev.ordersupport.tools.ToolContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** The same three questions, with the same list result, and different amounts and kinds of context around them. */
public final class ContextExperiment {
    record Question(String text, List<String> mustMention, String firstOrderNamed) {
    }

    record Variant(String name, String instructions, int earlierTurns, boolean arrivesNext) {
    }

    static final List<Question> QUESTIONS = List.of(
            new Question("Which of my open orders arrives first?", List.of("1042"), "1042"),
            new Question("Which of my orders have been delivered?", List.of("1044", "1045"), null),
            new Question("What is the status of my newest order?", List.of("1043", "PROCESSING"), "1043"));

    /** Eight earlier turns of a plausible conversation, all true, none about the question asked. */
    static final List<String> EARLIER = List.of(
            "Hi, I ordered a lamp last month.", "Thanks for getting in touch. How can I help with your order?",
            "Where is my order 1045?", "Order 1045 was delivered on 2026-09-01.",
            "Can I get a refund for it?", "Order 1045 was delivered more than 30 days ago, so a refund request would be reviewed by a person.",
            "OK. What is your returns policy?", "I do not have information about our returns policy. A member of the support team will reply about it.",
            "Where is order 1044?", "Order 1044 was delivered on 2026-10-10.",
            "Can you tell me the shipping costs?", "I do not have information about shipping costs. A member of the support team will reply.",
            "Has order 1042 shipped?", "Order 1042 has shipped and is expected to be delivered on 2026-10-27.",
            "Great, thanks.", "Is there anything else I can help with?");

    static final Pattern ORDER_ID = Pattern.compile("\\b\\d{4}\\b");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public static void main(String[] args) {
        var model = new OllamaModelClient("http://localhost:11434", "gemma4:e2b", 8192);
        var orders = new InMemoryOrders();
        List<Tool> tools = List.of(new OrderStatusTool(orders), new ListOrdersTool(orders));
        String withFact = new ListOrdersTool(orders).execute(new ToolContext("C-100", "r"), Map.of()).content();
        String instructions = Prompt.load("assistant", 4).text();
        var variants = List.of(
                new Variant("the list as in 4.07", instructions, 0, false),
                new Variant("+ 8 earlier turns", instructions, 8, false),
                new Variant("+ an instruction", instructions + "\nTo say which order arrives first, compare the "
                        + "expectedDelivery dates of the open orders: the earliest date arrives first.", 0, false),
                new Variant("+ a computed fact (arrivesNext)", instructions, 0, true));
        for (Variant variant : variants) {
            String list = variant.arrivesNext() ? withFact : without(withFact, "arrivesNext");
            int right = 0, calls = 0;
            long tokens = 0;
            for (Question question : QUESTIONS) {
                for (int run = 0; run < 3; run++) {
                    var messages = new ArrayList<Message>();
                    messages.add(Message.system(variant.instructions()));
                    for (int i = 0; i < variant.earlierTurns() * 2; i += 2) {
                        messages.add(Message.user(EARLIER.get(i)));
                        messages.add(Message.assistant(EARLIER.get(i + 1)));
                    }
                    messages.add(Message.user(question.text()));
                    messages.add(new Message("assistant", "", List.of(new ToolCall("list_orders", Map.of())), null));
                    messages.add(Message.toolResult("list_orders", list));
                    var reply = model.chat(ModelRequest.of(messages, tools.stream().map(Tool::spec).toList(),
                            GenerationOptions.ANSWER));
                    String text = reply.message().content();
                    var first = ORDER_ID.matcher(text);
                    boolean ok = question.mustMention().stream().allMatch(text::contains)
                            && (question.firstOrderNamed() == null || first.find() && first.group().equals(question.firstOrderNamed()));
                    right += ok ? 1 : 0;
                    calls++;
                    tokens += reply.promptTokens();
                    if (run == 0) {
                        System.out.printf("  %-4s %-40s %s%n", ok ? "ok" : "FAIL", question.text(), text.replace("\n", " "));
                    }
                }
            }
            System.out.printf("%s: %d/%d right, %d prompt tokens per call%n%n", variant.name(), right, calls, tokens / calls);
        }
    }

    /** The result without one field, to measure what the field is worth. */
    static String without(String result, String field) {
        var tree = (ObjectNode) JSON.readTree(result);
        tree.path("orders").forEach(order -> ((ObjectNode) order).remove(field));
        return JSON.writeValueAsString(tree);
    }
}
