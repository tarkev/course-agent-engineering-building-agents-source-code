package com.tarkev.ordersupport.service;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("assistant")
public record AssistantProperties(
        @NotBlank String ollamaBaseUrl,
        @NotBlank String model,
        @Min(4096) int numCtx,
        @NotNull Duration modelTimeout,
        @Min(1) @Max(3) int modelAttempts,
        @Min(0) int historyTokenBudget,
        @Min(1) int contextLogRequests,
        @NotBlank String temporalTarget,
        String refundJournal,
        @Min(1) int maxConcurrentRequests,
        @NotNull Duration admissionWait,
        String fallbackModel,
        String fallbackBaseUrl,
        @NotEmpty List<String> callerKeys) {
}
