package com.arpit.schoolsync.api;

import java.util.Map;
import org.springframework.http.HttpStatus;

/** An expected failure that becomes an application/problem+json response. {@code code} is the short type suffix. */
public class ProblemException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final Map<String, Object> extra;

    public ProblemException(HttpStatus status, String code, String detail) {
        this(status, code, detail, Map.of());
    }

    public ProblemException(HttpStatus status, String code, String detail, Map<String, Object> extra) {
        super(detail);
        this.status = status;
        this.code = code;
        this.extra = extra;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
    public Map<String, Object> extra() { return extra; }
}
