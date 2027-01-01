package com.tarkev.ordersupport.context;

import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.tools.ToolSpec;
import io.opentelemetry.api.trace.Span;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What every model call of a request received, by trace id, for the last requests only. */
public final class ContextLog {
    /** One model call as sent: the messages, the names of the tools offered, and the reply. */
    public record Call(List<Message> messages, List<String> tools, Message reply, int promptTokens) {
    }

    private final Map<String, List<Call>> byTrace;

    public ContextLog(int requestsKept) {
        this.byTrace = new LinkedHashMap<>() {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, List<Call>> eldest) {
                return size() > requestsKept;
            }
        };
    }

    /** The model client every caller uses; it records each request under the trace it belongs to. */
    public ModelClient recording(ModelClient model) {
        return (ModelRequest request) -> {
            var reply = model.chat(request);
            var call = new Call(request.messages(), request.tools().stream().map(ToolSpec::name).toList(),
                    reply.message(), reply.promptTokens());
            String traceId = Span.current().getSpanContext().getTraceId();
            synchronized (byTrace) {
                byTrace.computeIfAbsent(traceId, id -> new ArrayList<>()).add(call);
            }
            return reply;
        };
    }

    public List<Call> callsOf(String traceId) {
        synchronized (byTrace) {
            return List.copyOf(byTrace.getOrDefault(traceId, List.of()));
        }
    }
}
