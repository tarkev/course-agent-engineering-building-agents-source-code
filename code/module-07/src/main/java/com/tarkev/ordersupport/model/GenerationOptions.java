package com.tarkev.ordersupport.model;

public record GenerationOptions(double temperature, int maxOutputTokens) {
    public static final GenerationOptions ANSWER = new GenerationOptions(0, 400);
}
