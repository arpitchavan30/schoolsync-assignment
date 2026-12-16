package com.arpit.schoolsync.service;

import com.arpit.schoolsync.api.ProblemException;
import com.arpit.schoolsync.db.RawRecords;
import com.arpit.schoolsync.db.SuggestionStore;
import com.arpit.schoolsync.db.VersionStore;
import com.arpit.schoolsync.domain.ChangeType;
import com.arpit.schoolsync.domain.CheckResult;
import com.arpit.schoolsync.domain.Column;
import com.arpit.schoolsync.domain.Decision;
import com.arpit.schoolsync.domain.Design;
import com.arpit.schoolsync.domain.SuggestionChecker;
import com.arpit.schoolsync.domain.VersionDiff;
import com.arpit.schoolsync.json.DesignJson;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/** Checks suggestions against the raw rows, saves approved designs as versions, and handles human approval. */
@Service
public class SuggestionService {

    private final RawRecords raw;
    private final VersionStore versions;
    private final SuggestionStore suggestions;
    private final TransactionTemplate tx;

    public SuggestionService(RawRecords raw, VersionStore versions, SuggestionStore suggestions, TransactionTemplate tx) {
        this.raw = raw;
        this.versions = versions;
        this.suggestions = suggestions;
        this.tx = tx;
    }

    /** POST /suggestions */
    public Map<String, Object> submit(String dataset, List<Column> columns) {
        if (!raw.datasetExists(dataset)) {
            throw Failures.datasetNotFound(dataset);
        }
        List<CheckResult> checks = runChecks(dataset, columns);
        return tx.execute(status -> {
            versions.lockDataset(dataset);
            Optional<VersionStore.VersionRow> latest = versions.latest(dataset);
            VersionDiff diff = VersionDiff.compute(latest.map(VersionStore.VersionRow::columns).orElse(null), columns);
            Decision decision = Decision.decide(checks, diff);
            Integer version = decision == Decision.APPROVED ? saveOrReuse(dataset, columns, latest, diff) : null;
            UUID id = UUID.randomUUID();
            Map<String, Object> result = resultBody(id, dataset, decision, version, diff, checks);
            suggestions.insert(id, dataset, columns, decision, version, result, null);
            return result;
        });
    }

    /** GET /suggestions/{id}: the suggestion with its latest check result. */
    public JsonNode get(UUID id) {
        return suggestions.find(id).orElseThrow(Failures::suggestionNotFound).result();
    }

    /** POST /suggestions/{id}/approve */
    public Map<String, Object> approve(UUID id, JsonNode overrides, String approvedBy) {
        SuggestionStore.Stored stored = suggestions.find(id).orElseThrow(Failures::suggestionNotFound);
        if (stored.decision() == Decision.APPROVED) {
            throw new ProblemException(HttpStatus.CONFLICT, "already_approved", "This suggestion is already approved.");
        }
        List<String> problems = new ArrayList<>();
        List<Column> merged = DesignJson.applyOverrides(stored.design(), overrides, problems);
        if (problems.isEmpty()) {
            problems.addAll(Design.problems(merged));
        }
        if (!problems.isEmpty()) {
            throw Failures.invalid("invalid_approval", problems);
        }
        String dataset = stored.dataset();
        List<CheckResult> checks = runChecks(dataset, merged);

        return tx.execute(status -> {
            versions.lockDataset(dataset);
            Optional<VersionStore.VersionRow> latest = versions.latest(dataset);
            VersionDiff diff = VersionDiff.compute(latest.map(VersionStore.VersionRow::columns).orElse(null), merged);
            if (!Decision.dataChecksPass(checks)) {
                // A person cannot approve past a data problem: nothing is saved, and the new result is returned.
                Map<String, Object> result = resultBody(id, dataset, Decision.decide(checks, diff), null, diff, checks);
                throw Failures.conflict("checks_failed",
                        "A data check still fails: " + failingChecks(checks) + ". Nothing was saved.",
                        Map.of("result", result));
            }
            int version = saveOrReuse(dataset, merged, latest, diff);
            Map<String, Object> result = resultBody(id, dataset, Decision.APPROVED, version, diff, checks);
            suggestions.update(id, merged, Decision.APPROVED, version, result, approvedBy);
            return result;
        });
    }

    // ---- helpers ----------------------------------------------------------------------------------------

    /** Streams the raw rows once through the pure checker. */
    List<CheckResult> runChecks(String dataset, List<Column> columns) {
        SuggestionChecker checker = new SuggestionChecker(columns);
        raw.scan(dataset, columns.stream().map(Column::sourceName).toList(), checker::accept);
        return checker.results();
    }

    /** Saves a new version, or returns the latest one's number when the design is identical to it. */
    private int saveOrReuse(String dataset, List<Column> columns, Optional<VersionStore.VersionRow> latest,
            VersionDiff diff) {
        if (diff.type() == null) {
            return latest.orElseThrow().version();
        }
        return versions.insert(dataset, columns, diff.type());
    }

    private static String failingChecks(List<CheckResult> checks) {
        return checks.stream().filter(c -> c.check().isDataCheck() && !c.passed())
                .map(c -> c.check().json() + (c.column() == null ? "" : " on " + c.column()))
                .reduce((a, b) -> a + ", " + b).orElse("");
    }

    static Map<String, Object> resultBody(UUID id, String dataset, Decision decision, Integer version, VersionDiff diff,
            List<CheckResult> checks) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("suggestion_id", id.toString());
        m.put("dataset", dataset);
        m.put("decision", decision.json());
        m.put("version", version);
        ChangeType type = diff.type();
        m.put("change_type", type == null ? null : type.json());
        m.put("checks", checks.stream().map(SuggestionService::checkBody).toList());
        return m;
    }

    private static Map<String, Object> checkBody(CheckResult c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("check", c.check().json());
        m.put("column", c.column());
        m.put("passed", c.passed());
        m.put("checked", c.checked());
        m.put("failed", c.failed());
        m.put("failure_rate", c.failureRate());
        m.put("sample_rows", c.sampleRows().stream()
                .map(r -> Map.of("source_file", r.sourceFile(), "source_row", r.sourceRow())).toList());
        return m;
    }
}
