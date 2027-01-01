package com.tarkev.ordersupport.classification;

import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.ModelUnavailable;
import com.tarkev.ordersupport.prompts.Prompt;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import java.util.List;

public final class ModelClassifier {
    static final GenerationOptions OPTIONS = new GenerationOptions(0, 64);

    public record Result(ClassificationOutcome outcome, int promptTokens, int outputTokens) {
        public SupportCategory category() {
            return outcome instanceof ClassificationOutcome.Valid valid
                    ? valid.classification().category() : SupportCategory.OTHER;
        }

        public String orderId() {
            return outcome instanceof ClassificationOutcome.Valid valid ? valid.classification().orderId() : null;
        }
    }

    private final ModelClient model;
    private final Prompt prompt;
    private final Tracer tracer;
    private final ClassificationParser parser = new ClassificationParser();

    public ModelClassifier(ModelClient model, Prompt prompt, Tracer tracer) {
        this.model = model;
        this.prompt = prompt;
        this.tracer = tracer;
    }

    public Result classify(String message) {
        Span span = tracer.spanBuilder("classification").setAttribute("prompt.id", prompt.id()).startSpan();
        try (Scope ignored = span.makeCurrent()) {
            var request = new ModelRequest(List.of(Message.system(prompt.text()),
                    Message.user("Customer message:\n<<<\n" + message + "\n>>>")), List.of(), OPTIONS,
                    ClassificationSchema.SCHEMA);
            var reply = model.chat(request);
            var outcome = parser.parse(reply.message().content(), message);
            var result = new Result(outcome, reply.promptTokens(), reply.outputTokens());
            span.setAttribute("classification.outcome",
                    outcome instanceof ClassificationOutcome.Invalid invalid ? invalid.reason() : "valid");
            span.setAttribute("classification.category", result.category().name());
            span.setAttribute("classification.has_order_id", result.orderId() != null);
            span.setAttribute("model.name", reply.model());
            span.setAttribute("model.prompt_tokens", result.promptTokens());
            span.setAttribute("model.output_tokens", result.outputTokens());
            return result;
        } catch (ModelUnavailable e) {
            // the router falls back to rules and records why on its span; this span says why it has no tokens
            span.setStatus(StatusCode.ERROR);
            span.setAttribute("model.unavailable_reason", e.reason());
            throw e;
        } finally {
            span.end();
        }
    }
}
