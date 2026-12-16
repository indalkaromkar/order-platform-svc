package com.orderplatform.orderservice.config;

import java.io.IOException;
import java.util.UUID;

import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.orderplatform.orderservice.service.RequestContext;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Assigns a request id to every call, echoes it back in the {@code X-Request-Id} header and puts
 * it in the logging MDC so every log line of a request can be correlated.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    static final String MDC_REQUEST_ID = "requestId";
    static final String MDC_CALLER_SERVICE = "callerService";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String requestId = request.getHeader(RequestContext.REQUEST_ID_HEADER);
        if (requestId == null || requestId.isBlank()) {
            requestId = UUID.randomUUID().toString();
        }
        String callerService = request.getHeader(RequestContext.CALLER_SERVICE_HEADER);

        response.setHeader(RequestContext.REQUEST_ID_HEADER, requestId);
        RequestContext.set(callerService, requestId);
        MDC.put(MDC_REQUEST_ID, requestId);
        MDC.put(MDC_CALLER_SERVICE, RequestContext.callerService());

        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_REQUEST_ID);
            MDC.remove(MDC_CALLER_SERVICE);
            RequestContext.clear();
        }
    }
}
