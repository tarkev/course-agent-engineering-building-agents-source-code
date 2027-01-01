package com.tarkev.ordersupport.service;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tarkev.ordersupport.context.ContextLog;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.ToolCall;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = "management.tracing.export.enabled=false")
@AutoConfigureMockMvc
class ServiceTest {
    /** Routes everything as a status question, looks up 1042, then answers: no Ollama needed. */
    @TestConfiguration
    static class ScriptedModel {
        @Bean
        @Primary
        ModelClient scriptedModel(ContextLog contextLog) {
            ModelClient scripted = (ModelRequest request) -> {
                if (request.responseFormat() != null) {
                    return reply(Message.assistant("{\"category\":\"ORDER_STATUS\",\"orderId\":\"1042\"}"));
                }
                boolean looked = request.messages().stream().anyMatch(m -> m.role().equals("tool"));
                return reply(looked ? Message.assistant("Order 1042 has shipped.")
                        : new Message("assistant", "", List.of(new ToolCall("get_order_status", Map.of("orderId", "1042"))), null));
            };
            return contextLog.recording(scripted);
        }

        private static ModelClient.Reply reply(Message message) {
            return new ModelClient.Reply(message, "scripted", 10, 5, "stop", 0);
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    ContextEndpoint context;
    @Autowired
    MessageRequests requests;
    @Autowired
    CallerTokens tokens;

    @Test
    void answersThroughTheApiAndKeepsTheContextForInspection() throws Exception {
        String body = mvc.perform(post("/conversations/c-1/messages").header("X-Customer-Id", "C-100")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"Where is my order 1042?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value("Order 1042 has shipped."))
                .andReturn().getResponse().getContentAsString();

        String traceId = JsonMapper.builder().build().readTree(body).path("traceId").asString();
        assertTrue(context.context(traceId).contains("get_order_status: {\"outcome\":\"found\""), context.context(traceId));
    }

    @Test
    void anotherCustomersConversationDoesNotExistAndEmptyMessagesAreRefused() throws Exception {
        mvc.perform(post("/conversations/c-2/messages").header("X-Customer-Id", "C-100")
                .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"Where is my order 1042?\"}")).andExpect(status().isOk());
        mvc.perform(post("/conversations/c-2/messages").header("X-Customer-Id", "C-200")
                .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"And my orders?\"}")).andExpect(status().isNotFound());
        mvc.perform(post("/conversations/c-3/messages").header("X-Customer-Id", "C-100")
                .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void aRetriedMessageGetsTheFirstAnswerAndARunningOneIsNotRunTwice() throws Exception {
        var send = post("/conversations/c-4/messages").header("X-Customer-Id", "C-100").header("Idempotency-Key", "m-1")
                .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"Where is my order 1042?\"}");
        String first = mvc.perform(send).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String retry = mvc.perform(send).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals(first, retry);   // the same trace id: the assistant did not run again
        mvc.perform(get("/conversations/c-4/messages/m-1").header("X-Customer-Id", "C-100"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.text").value("Order 1042 has shipped."));
        mvc.perform(get("/conversations/c-4/messages/m-1").header("X-Customer-Id", "C-200")).andExpect(status().isNotFound());

        requests.claim("c-4", "m-2");   // another instance is running this message right now
        mvc.perform(post("/conversations/c-4/messages").header("X-Customer-Id", "C-100").header("Idempotency-Key", "m-2")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"And order 1043?\"}"))
                .andExpect(status().isAccepted()).andExpect(header().string("Location", "/conversations/c-4/messages/m-2"));
    }

    /** Every request that names a customer and carries no token gets that customer's token, as the chat backend's would. */
    @TestConfiguration
    static class SignedRequests {
        @Bean
        MockMvcBuilderCustomizer signedRequests(CallerTokens tokens) {
            return builder -> builder.defaultRequest(get("/").with(request -> {
                String customer = request.getHeader("X-Customer-Id");
                if (customer != null && request.getHeader("Authorization") == null) {
                    request.addHeader("Authorization", "Bearer " + tokens.sign(customer, "customer", Duration.ofMinutes(1)));
                }
                return request;
            }));
        }
    }

    @Test
    void aCallWithAnInvalidTokenOrWithAnotherCustomersTokenIsRefused() throws Exception {
        mvc.perform(post("/conversations/c-6/messages").header("X-Customer-Id", "C-100").header("Authorization", "Bearer forged")
                .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"Where is my order 1042?\"}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/conversations/c-6/messages").header("X-Customer-Id", "C-100")
                .header("Authorization", "Bearer " + tokens.sign("C-200", "customer", Duration.ofMinutes(1)))
                .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"Where is my order 1042?\"}")).andExpect(status().isForbidden());
    }
}
