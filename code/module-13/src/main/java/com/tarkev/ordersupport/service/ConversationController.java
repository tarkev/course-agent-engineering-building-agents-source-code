package com.tarkev.ordersupport.service;

import com.tarkev.ordersupport.SupportDesk;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.api.trace.Span;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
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
    private final MessageRequests requests;

    ConversationController(SupportDesk desk, Conversations conversations, MessageRequests requests, MeterRegistry registry) {
        this.desk = desk;
        this.conversations = conversations;
        this.requests = requests;
        this.unavailable = registry.counter("conversation.store.unavailable");
    }

    /** Waits for the answer; with an Idempotency-Key, a retry of the same message never runs the assistant twice. */
    @PostMapping("/conversations/{conversationId}/messages")
    ResponseEntity<AnswerResponse> message(@PathVariable String conversationId, @RequestHeader("X-Customer-Id") String customerId,
            @RequestHeader(name = "Idempotency-Key", required = false) String messageId,
            @Valid @RequestBody MessageRequest request) {
        // another customer's conversation looks exactly like one that does not exist
        var conversation = conversations.of(conversationId, customerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (messageId != null) {
            var claim = requests.claim(conversationId, messageId);
            Span.current().setAttribute("message.claim", claim.getClass().getSimpleName().toLowerCase());
            switch (claim) {
                case MessageRequests.Claim.Answered answered -> {
                    return ResponseEntity.ok(new AnswerResponse(answered.text(), answered.traceId()));
                }
                case MessageRequests.Claim.Running running -> {
                    return stillRunning(conversationId, messageId);
                }
                case MessageRequests.Claim.Run run -> {
                }
            }
        }
        try {
            int before = conversation.turnCount();
            var answer = desk.handle(customerId, conversation, request.text());
            conversations.saveTurns(conversationId, conversation, before);
            if (messageId != null) {
                requests.answered(conversationId, messageId, answer.text(), answer.traceId());
            }
            return ResponseEntity.ok(new AnswerResponse(answer.text(), answer.traceId()));
        } catch (RuntimeException e) {
            if (messageId != null) {
                requests.release(conversationId, messageId);
            }
            throw e;
        }
    }

    /** No history, no answer: the chat backend is told to retry rather than kept waiting. */
    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<Void> storeUnavailable(DataAccessException e) {
        unavailable.increment();
        LOG.warn("conversation store unavailable: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, "30").build();
    }

    /** The answer to a message the caller stopped waiting for: 200 with it, 202 while it is running. */
    @GetMapping("/conversations/{conversationId}/messages/{messageId}")
    ResponseEntity<AnswerResponse> answer(@PathVariable String conversationId, @PathVariable String messageId,
            @RequestHeader("X-Customer-Id") String customerId) {
        return switch (requests.find(conversationId, messageId, customerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND))) {
            case MessageRequests.Claim.Answered answered -> ResponseEntity.ok(new AnswerResponse(answered.text(), answered.traceId()));
            default -> stillRunning(conversationId, messageId);
        };
    }

    private static ResponseEntity<AnswerResponse> stillRunning(String conversationId, String messageId) {
        return ResponseEntity.accepted().location(URI.create("/conversations/" + conversationId + "/messages/" + messageId))
                .header(HttpHeaders.RETRY_AFTER, "2").build();
    }
}
