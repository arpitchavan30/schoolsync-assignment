package com.arpit.schoolsync.it;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A small HTTP client for one school group, like tests/public/kit.py: paths are relative to /v1/tenants/{tenant}. */
public final class Api {

    public record Resp(int status, String contentType, JsonNode body) {}

    public static final JsonMapper MAPPER = new JsonMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private final String base;
    public final String tenant;
    private final String key;

    public Api(int port, String tenant, String key) {
        this.base = "http://localhost:" + port;
        this.tenant = tenant;
        this.key = key;
    }

    public static Map<String, String> keys() {
        try {
            JsonNode n = MAPPER.readTree(Files.readString(Path.of("seed/tenants.json")));
            Map<String, String> byTenant = new LinkedHashMap<>();
            for (var e : n.properties()) {
                byTenant.put(e.getValue().stringValue(), e.getKey());
            }
            return byTenant;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public Resp get(String path) {
        return send("GET", "/v1/tenants/" + tenant + path, null);
    }

    public Resp getAbsolute(String absolutePath) {
        return send("GET", absolutePath, null);
    }

    public Resp post(String path, Object body) {
        return send("POST", "/v1/tenants/" + tenant + path, body == null ? null : MAPPER.writeValueAsString(body));
    }

    public Resp postRaw(String path, String rawJson) {
        return send("POST", "/v1/tenants/" + tenant + path, rawJson);
    }

    private Resp send(String method, String path, String body) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofMinutes(3));
            if (key != null) {
                b.header("X-Api-Key", key);
            }
            if (body != null) {
                b.header("Content-Type", "application/json");
                b.method(method, HttpRequest.BodyPublishers.ofString(body));
            } else {
                b.method(method, HttpRequest.BodyPublishers.noBody());
            }
            HttpResponse<String> r = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
            String text = r.body();
            JsonNode json = text == null || text.isBlank() ? null : MAPPER.readTree(text);
            return new Resp(r.statusCode(), r.headers().firstValue("content-type").orElse(""), json);
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- the same helpers as kit.py -----------------------------------------------------------------

    public JsonNode suggest(String dataset, List<Map<String, Object>> columns, int expect) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenant_id", tenant);
        body.put("dataset", dataset);
        body.put("columns", columns);
        Resp r = post("/suggestions", body);
        if (r.status != expect) {
            throw new AssertionError("suggest " + dataset + ": " + r.status + " " + r.body);
        }
        return r.body;
    }

    public JsonNode suggest(String dataset, List<Map<String, Object>> columns) {
        return suggest(dataset, columns, 201);
    }

    public JsonNode approve(String suggestionId, List<Map<String, Object>> columns, int expect) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("approved_by", "tests");
        if (columns != null) {
            body.put("columns", columns);
        }
        Resp r = post("/suggestions/" + suggestionId + "/approve", body);
        if (r.status != expect) {
            throw new AssertionError("approve: " + r.status + " " + r.body);
        }
        return r.body;
    }

    public JsonNode approve(String suggestionId, List<Map<String, Object>> columns) {
        return approve(suggestionId, columns, 200);
    }

    public List<JsonNode> versions(String dataset) {
        Resp r = get("/datasets/" + dataset + "/versions");
        if (r.status != 200) {
            throw new AssertionError("versions: " + r.status + " " + r.body);
        }
        List<JsonNode> out = new ArrayList<>();
        r.body.get("versions").forEach(out::add);
        return out;
    }

    /** Starts a build and waits for it to finish; returns the final job. */
    public JsonNode build(String dataset, int version) {
        Resp r = post("/datasets/" + dataset + "/builds", Map.of("version", version));
        if (r.status != 202) {
            throw new AssertionError("build: " + r.status + " " + r.body);
        }
        String jobId = r.body.get("job_id").stringValue();
        long deadline = System.currentTimeMillis() + 120_000;
        while (System.currentTimeMillis() < deadline) {
            JsonNode job = get("/jobs/" + jobId).body;
            String status = job.get("status").stringValue();
            if (status.equals("succeeded") || status.equals("failed")) {
                if (!status.equals("succeeded")) {
                    throw new AssertionError("build failed: " + job);
                }
                return job;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        throw new AssertionError("build of " + dataset + " v" + version + " did not finish in time");
    }

    /** All rows (or rejected items) of a version, following next_cursor. */
    public List<JsonNode> all(String dataset, Integer version, boolean rejected) {
        List<JsonNode> out = new ArrayList<>();
        String cursor = null;
        while (true) {
            String q = "?limit=1000" + (version == null ? "" : "&version=" + version)
                    + (cursor == null ? "" : "&cursor=" + cursor);
            Resp r = get("/datasets/" + dataset + (rejected ? "/rejected" : "/rows") + q);
            if (r.status != 200) {
                throw new AssertionError("page: " + r.status + " " + r.body);
            }
            r.body.get(rejected ? "items" : "rows").forEach(out::add);
            JsonNode next = r.body.get("next_cursor");
            if (next == null || next.isNull()) {
                return out;
            }
            cursor = next.stringValue();
        }
    }

    public Resp join(String leftDataset, String leftColumn, String rightDataset, String rightColumn) {
        return post("/joins/check", Map.of(
                "left", Map.of("dataset", leftDataset, "column", leftColumn),
                "right", Map.of("dataset", rightDataset, "column", rightColumn)));
    }
}
