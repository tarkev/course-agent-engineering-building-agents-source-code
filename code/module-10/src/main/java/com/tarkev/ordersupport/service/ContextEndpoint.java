package com.tarkev.ordersupport.service;

import com.tarkev.ordersupport.context.ContextLog;
import com.tarkev.ordersupport.context.ContextView;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.boot.actuate.endpoint.annotation.Selector;
import org.springframework.stereotype.Component;

/** 5.06's inspection view on the management port: GET /actuator/context/{traceId}, never on the public one. */
@Component
@Endpoint(id = "context")
class ContextEndpoint {
    private final ContextLog contextLog;

    ContextEndpoint(ContextLog contextLog) {
        this.contextLog = contextLog;
    }

    @ReadOperation(produces = "text/plain")
    String context(@Selector String traceId) {
        var calls = contextLog.callsOf(traceId);
        return calls.isEmpty() ? "No context kept for trace " + traceId + ".\n" : ContextView.render(calls);
    }
}
