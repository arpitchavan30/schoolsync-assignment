package com.arpit.schoolsync.service;

import com.arpit.schoolsync.db.CleanReader;
import com.arpit.schoolsync.db.JobStore;
import com.arpit.schoolsync.db.RawRecords;
import com.arpit.schoolsync.db.VersionStore;
import com.arpit.schoolsync.domain.Column;
import com.arpit.schoolsync.domain.Design;
import com.arpit.schoolsync.domain.JoinRules;
import com.arpit.schoolsync.domain.Meanings;
import com.arpit.schoolsync.json.DesignJson;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/** Versions, builds, jobs, reading clean rows and rejected values, and join checks. */
@Service
public class DatasetService {

    private static final int DEFAULT_LIMIT = 100;
    private static final int MAX_LIMIT = 1000;

    private final RawRecords raw;
    private final VersionStore versions;
    private final JobStore jobs;
    private final CleanReader reader;
    private final BuildService builds;

    public DatasetService(RawRecords raw, VersionStore versions, JobStore jobs, CleanReader reader, BuildService builds) {
        this.raw = raw;
        this.versions = versions;
        this.jobs = jobs;
        this.reader = reader;
        this.builds = builds;
    }

    // ---- versions ---------------------------------------------------------------------------------------

    public Map<String, Object> listVersions(String dataset) {
        requireDataset(dataset);
        List<Map<String, Object>> items = versions.list(dataset).stream().map(v -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("version", v.version());
            m.put("change_type", v.changeType().json());
            m.put("created_at", v.createdAt().toInstant().toString());
            return m;
        }).toList();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("dataset", dataset);
        body.put("versions", items);
        return body;
    }

    public Map<String, Object> getVersion(String dataset, String versionText) {
        requireDataset(dataset);
        Integer n = parseIntOrNull(versionText);
        VersionStore.VersionRow v = n == null ? null : versions.find(dataset, n).orElse(null);
        if (v == null) {
            throw Failures.versionNotFound(dataset, versionText);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("dataset", dataset);
        body.put("version", v.version());
        body.put("change_type", v.changeType().json());
        body.put("columns", DesignJson.toMaps(v.columns()));
        body.put("created_at", v.createdAt().toInstant().toString());
        return body;
    }

    // ---- builds and jobs --------------------------------------------------------------------------------

    public UUID startBuild(String dataset, JsonNode body) {
        JsonNode v = body == null ? null : body.get("version");
        if (v == null || !v.isIntegralNumber() || !v.canConvertToInt()) {
            throw Failures.invalid("invalid_build", "version is required and must be an integer");
        }
        requireDatasetName(dataset);
        return builds.start(dataset, v.intValue());
    }

    public Map<String, Object> getJob(String id) {
        UUID uuid = parseUuid(id);
        JobStore.Job j = uuid == null ? null : jobs.find(uuid).orElse(null);
        if (j == null) {
            throw new com.arpit.schoolsync.api.ProblemException(org.springframework.http.HttpStatus.NOT_FOUND,
                    "job_not_found", "No such job.");
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("job_id", j.id().toString());
        m.put("dataset", j.dataset());
        m.put("version", j.version());
        m.put("status", j.status());
        m.put("rows_received", j.received());
        m.put("rows_loaded", j.loaded());
        m.put("rows_rejected", j.rejected());
        m.put("error", j.error());
        return m;
    }

    // ---- reading ----------------------------------------------------------------------------------------

    public Map<String, Object> rows(String dataset, String versionText, String limitText, String cursor) {
        int limit = parseLimit(limitText);
        String afterFile = null;
        Integer afterRow = null;
        if (cursor != null && !cursor.isEmpty()) {
            String[] parts = decodeCursor(cursor).split("\u0000", -1);
            if (parts.length != 2 || parseIntOrNull(parts[1]) == null) {
                throw Failures.invalid("invalid_cursor", "The cursor is not valid.");
            }
            afterFile = parts[0];
            afterRow = Integer.valueOf(parts[1]);
        }
        CleanReader.Target target = resolveTarget(dataset, versionText);
        CleanReader.RowPage page = reader.rows(target, afterFile, afterRow, limit);
        String next = null;
        if (page.hasMore()) {
            Map<String, Object> last = page.rows().get(page.rows().size() - 1);
            next = encodeCursor(last.get("source_file") + "\u0000" + last.get("source_row"));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("dataset", dataset);
        body.put("version", target.version());
        body.put("rows", page.rows());
        body.put("next_cursor", next);
        return body;
    }

    public Map<String, Object> rejected(String dataset, String versionText, String limitText, String cursor) {
        int limit = parseLimit(limitText);
        if (versionText == null || versionText.isEmpty()) {
            throw Failures.invalid("version_required", "The version query parameter is required.");
        }
        long after = 0;
        if (cursor != null && !cursor.isEmpty()) {
            String c = decodeCursor(cursor);
            try {
                if (!c.startsWith("r:")) {
                    throw new NumberFormatException();
                }
                after = Long.parseLong(c.substring(2));
            } catch (NumberFormatException e) {
                throw Failures.invalid("invalid_cursor", "The cursor is not valid.");
            }
        }
        CleanReader.Target target = resolveTarget(dataset, versionText); // 404 / 409 as for rows
        List<CleanReader.RejectedItem> found = reader.rejected(dataset, target.version(), after, limit);
        boolean more = found.size() > limit;
        List<CleanReader.RejectedItem> page = more ? found.subList(0, limit) : found;
        List<Map<String, Object>> items = new ArrayList<>();
        for (CleanReader.RejectedItem r : page) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("source_file", r.sourceFile());
            m.put("source_row", r.sourceRow());
            m.put("column", r.column());
            m.put("value", r.value());
            m.put("reason", r.reason());
            items.add(m);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("dataset", dataset);
        body.put("version", target.version());
        body.put("items", items);
        body.put("next_cursor", more ? encodeCursor("r:" + page.get(page.size() - 1).ord()) : null);
        return body;
    }

    // ---- joins ------------------------------------------------------------------------------------------

    public Map<String, Object> joinCheck(JsonNode body) {
        if (body == null || !body.isObject() || body.get("left") == null || !body.get("left").isObject()
                || body.get("right") == null || !body.get("right").isObject()) {
            throw Failures.invalid("invalid_join", "left and right are required objects");
        }
        Side left = parseSide(body.get("left"), "left");
        Side right = parseSide(body.get("right"), "right");
        Resolved l = resolveSide(left, "left");
        Resolved r = resolveSide(right, "right");
        if (l.column.type() != r.column.type()) {
            throw Failures.invalid("type_mismatch", "The columns have different types: left is "
                    + l.column.type().json() + ", right is " + r.column.type().json() + ".");
        }
        CleanReader.Target lt = l.target != null ? l.target : requireBuilt(left.dataset, left.version);
        CleanReader.Target rt = r.target != null ? r.target : requireBuilt(right.dataset, right.version);
        CleanReader.JoinStats s = reader.joinStats(lt, l.column, rt, r.column);
        double matchRate = JoinRules.matchRate(s.leftWithValue(), s.matched());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("left_rows", s.leftRows());
        out.put("right_rows", s.rightRows());
        out.put("left_unique", s.leftUnique());
        out.put("right_unique", s.rightUnique());
        out.put("match_rate", matchRate);
        out.put("kind", JoinRules.kind(s.leftUnique(), s.rightUnique()).json());
        out.put("double_counts", s.doubleCounts());
        out.put("decision", JoinRules.isSafe(s.doubleCounts(), matchRate) ? "safe" : "unsafe");
        return out;
    }

    private record Side(String dataset, String column, Integer version) {}

    private record Resolved(Column column, CleanReader.Target target) {}

    private Side parseSide(JsonNode n, String where) {
        JsonNode ds = n.get("dataset");
        JsonNode col = n.get("column");
        JsonNode ver = n.get("version");
        List<String> problems = new ArrayList<>();
        if (ds == null || !ds.isString()) {
            problems.add(where + ".dataset is required");
        }
        if (col == null || !col.isString() || !Meanings.isValid(col.stringValue())) {
            problems.add(where + ".column must be one of the allowed meanings");
        }
        if (ver != null && !ver.isNull() && (!ver.isIntegralNumber() || !ver.canConvertToInt())) {
            problems.add(where + ".version must be an integer");
        }
        if (!problems.isEmpty()) {
            throw Failures.invalid("invalid_join", problems);
        }
        return new Side(ds.stringValue(), col.stringValue(), ver == null || ver.isNull() ? null : ver.intValue());
    }

    /** The column of the side, looked up by meaning; the build is looked up only when the column is fine. */
    private Resolved resolveSide(Side side, String where) {
        requireDataset(side.dataset);
        List<Column> columns;
        CleanReader.Target target = null;
        if (side.version != null) {
            columns = versions.find(side.dataset, side.version)
                    .orElseThrow(() -> Failures.versionNotFound(side.dataset, side.version)).columns();
        } else {
            target = reader.resolve(side.dataset, null).orElseThrow(() -> Failures.notBuilt(side.dataset, null));
            columns = target.columns();
        }
        Column column = columns.stream().filter(c -> c.meaning().equals(side.column)).findFirst().orElseThrow(
                () -> Failures.invalid("column_not_in_version",
                        where + ": the version has no column with meaning '" + side.column + "'."));
        return new Resolved(column, target);
    }

    private CleanReader.Target requireBuilt(String dataset, Integer version) {
        return reader.resolve(dataset, version).orElseThrow(() -> Failures.notBuilt(dataset, version));
    }

    // ---- shared helpers ---------------------------------------------------------------------------------

    /** The build to read: the version asked for, or the default (active, else highest built). */
    CleanReader.Target resolveTarget(String dataset, String versionText) {
        requireDataset(dataset);
        Integer version = null;
        if (versionText != null && !versionText.isEmpty()) {
            version = parseIntOrNull(versionText);
            if (version == null) {
                throw Failures.invalid("invalid_version", "version must be an integer");
            }
            if (versions.find(dataset, version).isEmpty()) {
                throw Failures.versionNotFound(dataset, version);
            }
        }
        final Integer wanted = version;
        Optional<CleanReader.Target> target = reader.resolve(dataset, wanted);
        return target.orElseThrow(() -> Failures.notBuilt(dataset, wanted));
    }

    private void requireDatasetName(String dataset) {
        if (dataset == null || !Design.DATASET_NAME.matcher(dataset).matches()) {
            throw Failures.datasetNotFound(dataset);
        }
    }

    private void requireDataset(String dataset) {
        requireDatasetName(dataset);
        if (!raw.datasetExists(dataset)) {
            throw Failures.datasetNotFound(dataset);
        }
    }

    private static int parseLimit(String text) {
        if (text == null || text.isEmpty()) {
            return DEFAULT_LIMIT;
        }
        Integer n = parseIntOrNull(text);
        if (n == null || n < 1 || n > MAX_LIMIT) {
            throw Failures.invalid("invalid_limit", "limit must be an integer from 1 to " + MAX_LIMIT);
        }
        return n;
    }

    private static Integer parseIntOrNull(String s) {
        try {
            return s == null ? null : Integer.valueOf(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static UUID parseUuid(String s) {
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String encodeCursor(String raw) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static String decodeCursor(String cursor) {
        try {
            return new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw Failures.invalid("invalid_cursor", "The cursor is not valid.");
        }
    }
}
