package com.arpit.schoolsync.tenant;

import com.arpit.schoolsync.api.Problems;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * The one place that decides which tenant a request belongs to.
 * Assigns a request ID, authenticates X-Api-Key against the path's tenant, binds the tenant for the
 * rest of the request (TenantContext + log MDC) and writes one access-log line.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestFilter.class);
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private final TenantAccess access;
    private final JsonMapper mapper;

    public RequestFilter(TenantAccess access, JsonMapper mapper) {
        this.access = access;
        this.mapper = mapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String requestId = req.getHeader("X-Request-Id");
        if (requestId == null || !SAFE_ID.matcher(requestId).matches()) {
            requestId = UUID.randomUUID().toString();
        }
        MDC.put("requestId", requestId);
        res.setHeader("X-Request-Id", requestId);
        long start = System.nanoTime();
        try {
            String path = req.getRequestURI();
            if (TenantAccess.isTenantPath(path)) {
                TenantAccess.Decision d = access.decide(path, req.getHeader("X-Api-Key"));
                switch (d.outcome()) {
                    case UNAUTHORIZED -> {
                        reject(res, HttpStatus.UNAUTHORIZED, "unauthorized", "Missing or unknown API key.");
                        return;
                    }
                    case NOT_FOUND -> {
                        reject(res, HttpStatus.NOT_FOUND, "not_found", "Not found.");
                        return;
                    }
                    case OK -> {
                        TenantContext.set(d.tenant());
                        MDC.put("tenant", d.tenant());
                    }
                }
            }
            chain.doFilter(req, res);
        } finally {
            log.info("{} {} -> {} in {} ms", req.getMethod(), req.getRequestURI(), res.getStatus(),
                    (System.nanoTime() - start) / 1_000_000);
            TenantContext.clear();
            MDC.remove("tenant");
            MDC.remove("requestId");
        }
    }

    private void reject(HttpServletResponse res, HttpStatus status, String code, String detail) throws IOException {
        res.setStatus(status.value());
        res.setContentType("application/problem+json");
        res.setCharacterEncoding("UTF-8");
        res.getWriter().write(mapper.writeValueAsString(Problems.body(status, code, detail, java.util.Map.of())));
    }
}
