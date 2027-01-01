package com.tarkev.ordersupport.service;

import io.micrometer.core.instrument.Counter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/** Admission for new messages, before any work is done: without a slot, 503 and when to come back (docs/api.md). */
class AdmissionFilter extends OncePerRequestFilter {
    private final Admission admission;
    private final Counter refused;

    AdmissionFilter(Admission admission, Counter refused) {
        this.admission = admission;
        this.refused = refused;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !(request.getMethod().equals("POST") && request.getRequestURI().endsWith("/messages"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Admission.Slot slot;
        try {
            slot = admission.enter();
        } catch (Admission.Overloaded e) {
            refused.increment();
            response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
            response.setHeader(HttpHeaders.RETRY_AFTER, "2");
            return;
        }
        try (slot) {
            chain.doFilter(request, response);
        }
    }
}
