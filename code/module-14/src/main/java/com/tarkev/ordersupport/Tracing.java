package com.tarkev.ordersupport;

import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;

public final class Tracing {
    private Tracing() {
    }

    public static OpenTelemetrySdk start(String serviceName) {
        var exporter = OtlpHttpSpanExporter.builder()
                .setEndpoint(System.getenv().getOrDefault("OTLP_TRACES_ENDPOINT",
                        "http://localhost:4318/v1/traces"))
                .build();
        var tracerProvider = SdkTracerProvider.builder()
                .setResource(Resource.getDefault().toBuilder().put("service.name", serviceName).build())
                .addSpanProcessor(BatchSpanProcessor.builder(exporter).build())
                .build();
        return OpenTelemetrySdk.builder().setTracerProvider(tracerProvider).build();
    }
}
