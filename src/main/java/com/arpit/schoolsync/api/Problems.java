package com.arpit.schoolsync.api;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;

/** Builds RFC 9457 problem bodies. The type URI always ends with the short code. */
public final class Problems {

    public static final String BASE = "https://schoolsync.dev/problems/";

    private Problems() {}

    public static URI type(String code) {
        return URI.create(BASE + code);
    }

    public static Map<String, Object> body(HttpStatus status, String code, String detail, Map<String, Object> extra) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", BASE + code);
        m.put("title", status.getReasonPhrase());
        m.put("status", status.value());
        m.put("detail", detail);
        m.putAll(extra);
        return m;
    }

    /** A stable short code for a status when the caller did not supply one. */
    public static String defaultCode(HttpStatus status) {
        return status.name().toLowerCase();
    }
}
