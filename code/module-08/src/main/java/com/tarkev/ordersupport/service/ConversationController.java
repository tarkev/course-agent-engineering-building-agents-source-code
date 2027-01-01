package com.tarkev.ordersupport.service;

import com.tarkev.ordersupport.SupportDesk;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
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

    ConversationController(SupportDesk desk, Conversations conversations) {
        this.desk = desk;
        this.conversations = conversations;
    }

    @PostMapping("/conversations/{conversationId}/messages")
    AnswerResponse message(@PathVariable String conversationId, @RequestHeader("X-Customer-Id") String customerId,
            @Valid @RequestBody MessageRequest request) {
        // another customer's conversation looks exactly like one that does not exist
        var conversation = conversations.of(conversationId, customerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var answer = desk.handle(customerId, conversation, request.text());
        return new AnswerResponse(answer.text(), answer.traceId());
    }
}
