package com.tarkev.ordersupport.prompts;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

public record Prompt(String id, String text) {
    public static Prompt load(String name, int version) {
        String id = name + "-v" + version;
        try (InputStream in = Prompt.class.getResourceAsStream("/prompts/" + id + ".txt")) {
            if (in == null) {
                throw new IllegalArgumentException("No prompt " + id + " on the classpath");
            }
            return new Prompt(id, new String(in.readAllBytes(), StandardCharsets.UTF_8).strip());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
