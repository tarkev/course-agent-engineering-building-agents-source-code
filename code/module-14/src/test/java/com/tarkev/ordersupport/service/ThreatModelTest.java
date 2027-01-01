package com.tarkev.ordersupport.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;

/** Every endpoint the service exposes has a row in docs/threat-model.md: a new endpoint without one fails the build. */
class ThreatModelTest {
    @Test
    void everyEndpointIsInTheThreatModel() throws Exception {
        String model = Files.readString(Path.of("docs/threat-model.md"));
        var endpoints = new ArrayList<String>();
        for (Class<?> controller : List.of(ConversationController.class, ReturnsController.class)) {
            for (Method method : controller.getDeclaredMethods()) {
                if (method.isAnnotationPresent(PostMapping.class)) {
                    endpoints.add("POST " + method.getAnnotation(PostMapping.class).value()[0]);
                } else if (method.isAnnotationPresent(GetMapping.class)) {
                    endpoints.add("GET " + method.getAnnotation(GetMapping.class).value()[0]);
                } else if (method.isAnnotationPresent(DeleteMapping.class)) {
                    endpoints.add("DELETE " + method.getAnnotation(DeleteMapping.class).value()[0]);
                }
            }
        }
        endpoints.add("GET /actuator/" + ContextEndpoint.class.getAnnotation(Endpoint.class).id());
        var missing = endpoints.stream().filter(endpoint -> !model.contains("`" + endpoint)).toList();
        assertEquals(List.of(), missing, "endpoints without a row in docs/threat-model.md");
    }
}
