package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.context.HistorySelection;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.conversation.TurnCompression;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.TokenEstimate;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.tools.OrderToolSpecs;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.memory.chat.TokenWindowChatMemory;
import dev.langchain4j.model.TokenCountEstimator;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.ollama.OllamaChatModel;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

/** The same conversations through LangChain4j's chat memories and through the project's Conversation, at one budget. */
public final class MemoryExperiment {
    record Turn(String question, String answer) {
    }

    /** The conversation, the follow-up, and the order the model should look up first ("list" for list_orders). */
    record Case(String id, List<Turn> earlier, String message, String expected) {
    }

    static final Turn LAMP = new Turn("Where is my lamp, order 1044?", "Order 1044 was delivered on 2026-10-10.");
    static final Turn PARCEL = new Turn("Where is order 1042?", "Order 1042 has shipped and is expected to be delivered on 2026-10-27.");
    static final Turn PREPARED = new Turn("Is order 1043 still being prepared?", "Order 1043 is being prepared and is expected on 2026-11-03.");
    static final List<Turn> SMALL_TALK = List.of(
            new Turn("What are your shipping costs?", "I do not have information about shipping costs. A member of the support team will reply about it."),
            new Turn("Do you ship to Austria?", "I do not have information about shipping destinations. A member of the support team will reply about it."),
            new Turn("Is there a phone number I can call?", "I do not have information about a phone number. A member of the support team will reply about it."),
            new Turn("When are you open?", "I do not have information about opening hours. A member of the support team will reply about it."));

    static final List<Case> CASES = List.of(
            new Case("refund-it", List.of(LAMP), "Can I get a refund for it?", "1044"),
            new Case("it-two-back", List.of(PARCEL, SMALL_TALK.get(2)), "Can you cancel it?", "1042"),
            new Case("new-question", List.of(SMALL_TALK.get(0), LAMP), "Where is my order 1042?", "1042"),
            new Case("new-topic", List.of(LAMP, SMALL_TALK.get(0)), "What is the status of my newest order?", "list"),
            new Case("list-after-lamp", List.of(LAMP), "Which of my orders have been delivered?", "list"),
            new Case("refund-it-far", concat(List.of(LAMP), SMALL_TALK), "Can I get a refund for it?", "1044"),
            new Case("cancel-it-far", concat(List.of(PREPARED), SMALL_TALK), "Please cancel it.", "1043"),
            new Case("arrive-it-far", concat(List.of(PARCEL), SMALL_TALK), "When will it arrive?", "1042"),
            new Case("near", concat(SMALL_TALK, List.of(LAMP)), "Can I get a refund for it?", "1044"));

    /** The project's estimate (2.02) behind LangChain4j's interface: memories are compared at one measure of size. */
    static final TokenCountEstimator ESTIMATE = new TokenCountEstimator() {
        public int estimateTokenCountInText(String text) {
            return TokenEstimate.of(List.of(Message.user(text)), List.of());
        }

        public int estimateTokenCountInMessage(ChatMessage message) {
            return TokenEstimate.of(List.of(toProject(message)), List.of());
        }

        public int estimateTokenCountInMessages(Iterable<ChatMessage> messages) {
            int total = 0;
            for (ChatMessage message : messages) {
                total += estimateTokenCountInMessage(message);
            }
            return total;
        }
    };

    static final int BUDGET = 200;

    public static void main(String[] args) {
        var json = JsonMapper.builder().build();
        var model = OllamaChatModel.builder().baseUrl("http://localhost:11434").modelName("gemma4:e2b")
                .think(false).numCtx(8192).temperature(0.0).numPredict(400).build();
        var tools = List.of(ToolSpecification.fromJson(json.writeValueAsString(OrderToolSpecs.GET_ORDER_STATUS)),
                ToolSpecification.fromJson(json.writeValueAsString(OrderToolSpecs.LIST_ORDERS)));
        String instructions = Prompt.load("assistant", 4).text();
        for (String memory : List.of("MessageWindowChatMemory(6)", "TokenWindowChatMemory(200)", "Conversation(200)")) {
            int right = 0, kept = 0, tokens = 0;
            for (Case c : CASES) {
                var history = history(memory, c);
                tokens += TokenEstimate.of(history.stream().map(MemoryExperiment::toProject).toList(), List.of());
                boolean needed = c.expected().equals("list") || history.stream().anyMatch(m -> text(m).contains(c.expected()));
                var messages = new ArrayList<ChatMessage>();
                messages.add(SystemMessage.from(instructions));
                messages.addAll(history);
                messages.add(UserMessage.from(c.message()));
                var reply = model.chat(ChatRequest.builder().messages(messages).toolSpecifications(tools).build()).aiMessage();
                String first = reply.hasToolExecutionRequests() ? reply.toolExecutionRequests().getFirst().name()
                        + reply.toolExecutionRequests().getFirst().arguments() : "answer: " + reply.text().replace("\n", " ");
                boolean ok = c.expected().equals("list") ? first.startsWith("list_orders") : first.contains("\"" + c.expected() + "\"");
                right += ok ? 1 : 0;
                kept += needed ? 1 : 0;
                System.out.printf("  %-27s %-4s %-15s history=%3d  %s%n", memory, ok ? "ok" : "MISS", c.id(),
                        TokenEstimate.of(history.stream().map(MemoryExperiment::toProject).toList(), List.of()), first);
            }
            System.out.printf("%s: %d/%d first calls right, reference kept in %d/%d, %d history tokens per case%n%n",
                    memory, right, CASES.size(), kept, CASES.size(), tokens / CASES.size());
        }
    }

    /** What each memory hands the model for the follow-up, without the system message. */
    static List<ChatMessage> history(String memory, Case c) {
        if (memory.startsWith("Conversation")) {
            var conversation = new Conversation(BUDGET, HistorySelection.REFERS_BACK, TurnCompression.DIGEST);
            c.earlier().forEach(turn -> conversation.record(turn.question(), turn.answer()));
            return conversation.historyFor(c.message()).stream().map(MemoryExperiment::toLangChain4j).toList();
        }
        ChatMemory chatMemory = memory.startsWith("Message") ? MessageWindowChatMemory.withMaxMessages(6)
                : TokenWindowChatMemory.withMaxTokens(BUDGET, ESTIMATE);
        c.earlier().forEach(turn -> {
            chatMemory.add(UserMessage.from(turn.question()));
            chatMemory.add(AiMessage.from(turn.answer()));
        });
        return chatMemory.messages();
    }

    static ChatMessage toLangChain4j(Message message) {
        return switch (message.role()) {
            case "system" -> SystemMessage.from(message.content());
            case "user" -> UserMessage.from(message.content());
            default -> AiMessage.from(message.content());
        };
    }

    static Message toProject(ChatMessage message) {
        return switch (message) {
            case SystemMessage system -> Message.system(system.text());
            case UserMessage user -> Message.user(user.singleText());
            case AiMessage ai -> Message.assistant(ai.text() == null ? "" : ai.text());
            default -> Message.user(message.toString());
        };
    }

    static String text(ChatMessage message) {
        return toProject(message).content();
    }

    static List<Turn> concat(List<Turn> first, List<Turn> second) {
        return java.util.stream.Stream.concat(first.stream(), second.stream()).toList();
    }
}
