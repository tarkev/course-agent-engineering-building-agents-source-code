package com.tarkev.ordersupport.service;

import com.tarkev.ordersupport.SupportDesk;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The assistant's API, called by the shop's chat backend. The customer id comes from that backend, which has
 * authenticated the customer; this service must not be reachable from anywhere else (Module 14).
 */
@RestController
class ConversationController {
    record MessageRequest(@NotBlank @Size(max = 2000) String text) {
    }

    record AnswerResponse(String text, String traceId) {
    }

    private final SupportDesk desk;
    private final Conversations conversations;
    private static final Logger LOG = LoggerFactory.getLogger(ConversationController.class);
    private final Counter unavailable;

    ConversationController(SupportDesk desk, Conversations conversations, MeterRegistry registry) {
        this.desk = desk;
        this.conversations = conversations;
        this.unavailable = registry.counter("conversation.store.unavailable");
    }

    @PostMapping("/conversations/{conversationId}/messages")
    AnswerResponse message(@PathVariable String conversationId, @RequestHeader("X-Customer-Id") String customerId,
            @Valid @RequestBody MessageRequest request) {
        // another customer's conversation looks exactly like one that does not exist
        var conversation = conversations.of(conversationId, customerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        int before = conversation.turnCount();
        var answer = desk.handle(customerId, conversation, request.text());
        conversations.saveTurns(conversationId, conversation, before);
        return new AnswerResponse(answer.text(), answer.traceId());
    }

    /** No history, no answer: the chat backend is told to retry rather than kept waiting. */
    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<Void> storeUnavailable(DataAccessException e) {
        unavailable.increment();
        LOG.warn("conversation store unavailable: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, "30").build();
    }
}
