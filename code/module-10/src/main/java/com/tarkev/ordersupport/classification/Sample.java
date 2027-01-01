package com.tarkev.ordersupport.classification;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

public record Sample(String id, SupportCategory label, String text) {
    public static List<Sample> load(Path file) throws IOException {
        return JsonMapper.builder().build().readValue(Files.readString(file), new TypeReference<List<Sample>>() {
        });
    }
}
