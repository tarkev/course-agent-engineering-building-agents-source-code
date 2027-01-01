package com.tarkev.ordersupport.retrieval;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/** One of the shop's policy documents as published: Markdown, its file name its id, its first line its title. */
public record PolicyDocument(String id, String title, String text) {
    public static List<PolicyDocument> loadAll(Path directory) {
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(file -> file.toString().endsWith(".md")).sorted().map(PolicyDocument::load).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static PolicyDocument load(Path file) {
        try {
            String text = Files.readString(file);
            String id = file.getFileName().toString().replace(".md", "");
            return new PolicyDocument(id, text.lines().findFirst().orElse(id).replaceFirst("^# ", ""), text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
