package com.tarkev.ordersupport.model;

import com.tarkev.ordersupport.tools.ToolSpec;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.exception.HttpException;
import dev.langchain4j.exception.ModelNotFoundException;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ResponseFormat;
import dev.langchain4j.model.chat.request.ResponseFormatType;
import dev.langchain4j.model.chat.request.json.JsonSchema;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.model.output.FinishReason;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The project's ModelClient on LangChain4j's ChatModel (ADR 0010): the framework owns the wire to Ollama, the project
 * owns everything that decides. Every setting the project depends on is explicit (7.01).
 */
public final class LangChain4jModelClient implements ModelClient {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<Map<String, Object>> ARGUMENTS = new TypeReference<>() {
    };

    private final ChatModel model;
    private final String modelName;

    public LangChain4jModelClient(String baseUrl, String modelName, int contextLength) {
        this.modelName = modelName;
        this.model = OllamaChatModel.builder().baseUrl(baseUrl).modelName(modelName)
                .numCtx(contextLength).think(false).temperature(0.0).maxRetries(0)
                .timeout(Duration.ofSeconds(120)).build();
    }

    @Override
    public Reply chat(ModelRequest request) {
        var builder = ChatRequest.builder().messages(toLangChain4j(request.messages()))
                .temperature(request.options().temperature()).maxOutputTokens(request.options().maxOutputTokens());
        if (request.responseFormat() != null) {
            // the project's own schema, read as JSON, never one derived from a Java type (7.03)
            builder.responseFormat(ResponseFormat.builder().type(ResponseFormatType.JSON).jsonSchema(JsonSchema.builder()
                    .name("response").rootElement(toSpecification(new ToolSpec("response", "", request.responseFormat()))
                            .parameters()).build()).build());
        }
        if (!request.tools().isEmpty()) {
            builder.toolSpecifications(request.tools().stream().map(LangChain4jModelClient::toSpecification).toList());
        }
        try {
            var response = model.chat(builder.build());
            var ai = response.aiMessage();
            var calls = ai.hasToolExecutionRequests() ? ai.toolExecutionRequests().stream()
                    .map(call -> new ToolCall(call.name(), JSON.readValue(call.arguments(), ARGUMENTS))).toList() : List.<ToolCall>of();
            return new Reply(new Message("assistant", ai.text() == null ? "" : ai.text(), calls, null),
                    response.modelName() == null ? modelName : response.modelName(), response.tokenUsage().inputTokenCount(),
                    response.tokenUsage().outputTokenCount(), response.finishReason() == FinishReason.LENGTH ? "length" : "stop", 0);
        } catch (ModelNotFoundException e) {
            throw new ModelCallFailed(404, e.getMessage(), e);
        } catch (HttpException e) {
            throw new ModelCallFailed(e.statusCode(), e.getMessage(), e);
        } catch (RuntimeException e) {
            throw new ModelCallFailed(0, "Model call through LangChain4j failed: " + e.getMessage(), e);
        }
    }

    /** The project's messages as LangChain4j's; a tool call gets an id so its result can refer to it. */
    static List<ChatMessage> toLangChain4j(List<Message> messages) {
        var out = new ArrayList<ChatMessage>();
        var pending = new ArrayList<ToolExecutionRequest>();
        int next = 0;
        for (Message message : messages) {
            switch (message.role()) {
                case "system" -> out.add(SystemMessage.from(message.content()));
                case "user" -> out.add(UserMessage.from(message.content()));
                case "tool" -> {
                    var call = pending.stream().filter(c -> c.name().equals(message.toolName())).findFirst()
                            .orElseThrow(() -> new IllegalStateException("tool result without a call: " + message.toolName()));
                    pending.remove(call);
                    out.add(ToolExecutionResultMessage.from(call, message.content()));
                }
                default -> {
                    if (message.toolCalls().isEmpty()) {
                        out.add(AiMessage.from(message.content()));
                    } else {
                        var requests = new ArrayList<ToolExecutionRequest>();
                        for (ToolCall call : message.toolCalls()) {
                            requests.add(ToolExecutionRequest.builder().id("call_" + next++).name(call.name())
                                    .arguments(JSON.writeValueAsString(call.arguments())).build());
                        }
                        pending.addAll(requests);
                        out.add(message.content().isBlank() ? AiMessage.from(requests) : AiMessage.from(message.content(), requests));
                    }
                }
            }
        }
        return out;
    }

    static ToolSpecification toSpecification(ToolSpec spec) {
        return ToolSpecification.fromJson(JSON.writeValueAsString(spec));
    }
}
