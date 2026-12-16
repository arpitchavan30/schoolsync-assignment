package com.arpit.schoolsync.api;

import com.arpit.schoolsync.service.DatasetService;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** Versions, builds, jobs, clean rows, rejected values and join checks. Thin: all rules live in the service. */
@RestController
@RequestMapping("/v1/tenants/{tenant}")
public class DatasetController {

    private final DatasetService service;

    private final com.arpit.schoolsync.service.ActivationService activation;

    public DatasetController(DatasetService service, com.arpit.schoolsync.service.ActivationService activation) {
        this.service = service;
        this.activation = activation;
    }

    @PostMapping("/datasets/{dataset}/versions/{version}/activate")
    public Map<String, Object> activate(@PathVariable String dataset, @PathVariable String version) {
        return activation.activate(dataset, version);
    }

    @PostMapping("/datasets/{dataset}/versions/{version}/rollback")
    public Map<String, Object> rollback(@PathVariable String dataset, @PathVariable String version) {
        return activation.rollback(dataset, version);
    }

    @GetMapping("/datasets/{dataset}/versions")
    public Map<String, Object> versions(@PathVariable String dataset) {
        return service.listVersions(dataset);
    }

    @GetMapping("/datasets/{dataset}/versions/{version}")
    public Map<String, Object> version(@PathVariable String dataset, @PathVariable String version) {
        return service.getVersion(dataset, version);
    }

    @PostMapping("/datasets/{dataset}/builds")
    public ResponseEntity<Map<String, Object>> build(@PathVariable String dataset,
            @RequestBody(required = false) JsonNode body) {
        UUID jobId = service.startBuild(dataset, body);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("job_id", jobId.toString()));
    }

    @GetMapping("/jobs/{jobId}")
    public Map<String, Object> job(@PathVariable String jobId) {
        return service.getJob(jobId);
    }

    @GetMapping("/datasets/{dataset}/rows")
    public Map<String, Object> rows(@PathVariable String dataset,
            @RequestParam(required = false) String version,
            @RequestParam(required = false) String limit,
            @RequestParam(required = false) String cursor) {
        return service.rows(dataset, version, limit, cursor);
    }

    @GetMapping("/datasets/{dataset}/rejected")
    public Map<String, Object> rejected(@PathVariable String dataset,
            @RequestParam(required = false) String version,
            @RequestParam(required = false) String limit,
            @RequestParam(required = false) String cursor) {
        return service.rejected(dataset, version, limit, cursor);
    }

    @PostMapping("/joins/check")
    public Map<String, Object> joinCheck(@RequestBody JsonNode body) {
        return service.joinCheck(body);
    }
}
