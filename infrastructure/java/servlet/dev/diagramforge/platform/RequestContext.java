package dev.diagramforge.platform;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

import org.slf4j.MDC;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class RequestContext extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(RequestContext.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                  FilterChain chain) throws ServletException, IOException {
        String id = Correlation.resolve(request.getHeader(Correlation.HEADER));
        response.setHeader(Correlation.HEADER, id);
        try (var ignored = MDC.putCloseable("correlationId", id)) {
            chain.doFilter(request, response);
            if (request.getRequestURI().startsWith("/api/")) {
                log.info("HTTP {} status={} correlation={}", request.getMethod(), response.getStatus(), id);
            }
        }
    }

    public static String id() {
        return Correlation.resolve(MDC.get("correlationId"));
    }
}
