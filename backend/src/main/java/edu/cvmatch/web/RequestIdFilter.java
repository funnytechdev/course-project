package edu.cvmatch.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Outermost filter: gives every request an id (X-Request-ID, also in logs and in
 * error bodies) and marks every response as not cacheable.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-ID";
    public static final String CORRELATION = "X-Correlation-Id";
    public static final String ATTRIBUTE = RequestIdFilter.class.getName() + ".id";
    private static final Pattern CLIENT_ID = Pattern.compile("^[A-Za-z0-9._-]{8,64}$");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        boolean create = "POST".equals(request.getMethod()) && "/api/v1/analyses".equals(request.getRequestURI());
        String correlation = request.getHeader(CORRELATION);
        String requestId = valid(correlation) ? correlation : acceptOrGenerate(request.getHeader(HEADER));
        request.setAttribute(ATTRIBUTE, requestId);
        applyHeaders(response, requestId);
        MDC.put("request_id", requestId);
        try {
            if (create) AnalysisEvents.record("received", "started", start);
            chain.doFilter(request, response);
        } finally {
            if (create) AnalysisEvents.record("completed", Integer.toString(response.getStatus()), start,
                    0, response.getHeader("X-Score-Failure"));
            MDC.remove("request_id");
        }
    }

    /** Also used by the error writer: an error dispatch may have reset the headers. */
    static void applyHeaders(HttpServletResponse response, String requestId) {
        response.setHeader(HEADER, requestId);
        response.setHeader(CORRELATION, requestId);
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("X-Content-Type-Options", "nosniff");
    }

    public static String currentId(HttpServletRequest request) {
        Object value = request.getAttribute(ATTRIBUTE);
        if (value instanceof String id) {
            return id;
        }
        String generated = UUID.randomUUID().toString();
        request.setAttribute(ATTRIBUTE, generated);
        return generated;
    }

    private static boolean valid(String value) {
        return value != null && CLIENT_ID.matcher(value).matches();
    }

    private static String acceptOrGenerate(String fromClient) {
        if (valid(fromClient)) {
            return fromClient;
        }
        return UUID.randomUUID().toString();
    }
}
