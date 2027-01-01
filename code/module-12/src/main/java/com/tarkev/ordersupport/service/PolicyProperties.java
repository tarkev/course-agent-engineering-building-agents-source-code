package com.tarkev.ordersupport.service;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("assistant.policies")
public record PolicyProperties(boolean enabled, @NotBlank String directory, @NotBlank String embeddingModel) {
}
