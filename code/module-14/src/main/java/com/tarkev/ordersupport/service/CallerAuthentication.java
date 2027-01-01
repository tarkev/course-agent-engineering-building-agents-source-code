package com.tarkev.ordersupport.service;

import io.opentelemetry.api.trace.Span;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * No header is believed on its own (14.05): every call carries a signed token, and the identity headers the
 * controllers read must name the token's subject. Customers reach conversations, inspectors inspections, the
 * support team the rest of a return, operators the context log. 401 without a valid token, 403 with the wrong one.
 */
class CallerAuthentication extends OncePerRequestFilter {
    private final CallerTokens tokens;

    CallerAuthentication(CallerTokens tokens) {
        this.tokens = tokens;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // health for the platform, metrics for Prometheus: labels from fixed sets, no customer data (12.03)
        return request.getRequestURI().startsWith("/actuator/health") || request.getRequestURI().equals("/actuator/prometheus");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String authorization = request.getHeader("Authorization");
        Optional<CallerTokens.Caller> caller = authorization == null || !authorization.startsWith("Bearer ")
                ? Optional.empty() : tokens.verify(authorization.substring("Bearer ".length()));
        if (caller.isEmpty()) {
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            return;
        }
        Span.current().setAttribute("caller.subject", caller.get().subject());
        Span.current().setAttribute("caller.role", caller.get().role());
        if (!allowed(request, caller.get())) {
            response.setStatus(HttpStatus.FORBIDDEN.value());
            return;
        }
        chain.doFilter(request, response);
    }

    static boolean allowed(HttpServletRequest request, CallerTokens.Caller caller) {
        String path = request.getRequestURI();
        if (path.startsWith("/conversations/")) {
            return caller.role().equals("customer") && caller.subject().equals(request.getHeader("X-Customer-Id"));
        }
        if (path.startsWith("/returns/") && path.endsWith("/inspection")) {
            return caller.role().equals("inspector") && caller.subject().equals(request.getHeader("X-Inspector-Id"));
        }
        if (path.startsWith("/returns/")) {
            return caller.role().equals("support");
        }
        return path.startsWith("/actuator/") && caller.role().equals("operator");
    }
}
