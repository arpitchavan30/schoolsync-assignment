package com.arpit.schoolsync.api;

import com.arpit.schoolsync.domain.Column;
import com.arpit.schoolsync.domain.Design;
import com.arpit.schoolsync.json.DesignJson;
import com.arpit.schoolsync.service.SuggestionService;
import com.arpit.schoolsync.tenant.TenantContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * Suggestion endpoints. The tenant is never read from the URL here: the request filter has already bound it,
 * and every query below picks it up from {@link TenantContext}.
 */
@RestController
@RequestMapping("/v1/tenants/{tenant}/suggestions")
public class SuggestionController {

    private final SuggestionService service;

    public SuggestionController(SuggestionService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@RequestBody JsonNode body) {
        List<String> problems = new ArrayList<>();
        if (body == null || !body.isObject()) {
            throw invalid("The request body must be a JSON object.");
        }
        JsonNode tenantId = body.get("tenant_id");
        if (tenantId != null && !tenantId.isNull()) {
            if (!tenantId.isString()) {
                problems.add("tenant_id must be a string");
            } else if (!tenantId.stringValue().equals(TenantContext.require())) {
                problems.add("tenant_id does not match the tenant in the path");
            }
        }
        JsonNode ds = body.get("dataset");
        String dataset = null;
        if (ds == null || !ds.isString()) {
            problems.add("dataset is required and must be a string");
        } else if (!Design.DATASET_NAME.matcher(ds.stringValue()).matches()) {
            problems.add("dataset must match ^[a-z][a-z0-9_]{0,62}$");
        } else {
            dataset = ds.stringValue();
        }
        List<Column> columns = DesignJson.parseColumns(body.get("columns"), problems);
        if (problems.isEmpty()) {
            problems.addAll(Design.problems(columns));
        }
        if (!problems.isEmpty()) {
            throw invalid(String.join("; ", problems));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(service.submit(dataset, columns));
    }

    @GetMapping("/{id}")
    public JsonNode get(@PathVariable String id) {
        return service.get(parseId(id));
    }

    @PostMapping("/{id}/approve")
    public Map<String, Object> approve(@PathVariable String id,
            @RequestBody(required = false) JsonNode body) {
        String approvedBy = null;
        JsonNode overrides = null;
        if (body != null && !body.isNull()) {
            if (!body.isObject()) {
                throw invalid("The request body must be a JSON object.");
            }
            JsonNode by = body.get("approved_by");
            if (by != null && !by.isNull()) {
                if (!by.isString()) {
                    throw invalid("approved_by must be a string");
                }
                approvedBy = by.stringValue();
            }
            overrides = body.get("columns");
        }
        return service.approve(parseId(id), overrides, approvedBy);
    }

    private static UUID parseId(String id) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            throw new ProblemException(HttpStatus.NOT_FOUND, "suggestion_not_found", "No such suggestion.");
        }
    }

    private static ProblemException invalid(String detail) {
        return new ProblemException(HttpStatus.UNPROCESSABLE_ENTITY, "invalid_suggestion", detail);
    }
}
