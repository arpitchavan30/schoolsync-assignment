package com.arpit.schoolsync.json;

import com.arpit.schoolsync.domain.Column;
import com.arpit.schoolsync.domain.ColumnType;
import com.arpit.schoolsync.domain.DateFormat;
import com.arpit.schoolsync.domain.Meanings;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/**
 * Converts between JSON and {@link Column}s. Parsing is strict (a string must be a JSON string, a boolean a
 * JSON boolean) and collects every problem so the caller can report them together as a 422.
 */
public final class DesignJson {

    private DesignJson() {}

    /** Parses a columns array. Problems are added to {@code problems}; the result is only usable if none were added. */
    public static List<Column> parseColumns(JsonNode columns, List<String> problems) {
        List<Column> out = new ArrayList<>();
        if (columns == null || !columns.isArray()) {
            problems.add("columns must be an array");
            return out;
        }
        for (int i = 0; i < columns.size(); i++) {
            Column c = parseColumn(columns.get(i), "columns[" + i + "]", problems);
            if (c != null) {
                out.add(c);
            }
        }
        return out;
    }

    private static Column parseColumn(JsonNode n, String where, List<String> problems) {
        if (n == null || !n.isObject()) {
            problems.add(where + " must be an object");
            return null;
        }
        int before = problems.size();
        String name = string(n, "source_name", where, true, problems);
        if (name != null && (name.isEmpty() || name.length() > 200)) {
            problems.add(where + ".source_name must be 1 to 200 characters");
        }
        String meaning = string(n, "meaning", where, true, problems);
        if (meaning != null && !Meanings.isValid(meaning)) {
            problems.add(where + ".meaning is not one of the allowed meanings: " + meaning);
        }
        ColumnType type = null;
        String typeText = string(n, "type", where, true, problems);
        if (typeText != null) {
            type = ColumnType.parse(typeText).orElse(null);
            if (type == null) {
                problems.add(where + ".type must be one of text, integer, decimal, date, boolean");
            }
        }
        DateFormat format = null;
        String formatText = string(n, "format", where, false, problems);
        if (type == ColumnType.DATE) {
            if (formatText == null) {
                problems.add(where + ".format is required for a date column");
            } else {
                format = DateFormat.parse(formatText).orElse(null);
                if (format == null) {
                    problems.add(where + ".format is not a supported date format: " + formatText);
                }
            }
        }
        Boolean canBeEmpty = bool(n, "can_be_empty", where, true, problems);
        Boolean partOfId = bool(n, "part_of_id", where, true, problems);
        List<String> empties = emptyValues(n, where, problems);
        Double confidence = confidence(n, where, problems);
        if (problems.size() > before) {
            return null;
        }
        return new Column(name, meaning, type, format, canBeEmpty, partOfId, empties, confidence);
    }

    /**
     * Applies an approval's column overrides to a design. Each override names a column by source_name and
     * changes only the fields it contains. Problems (unknown column, bad value) are added to {@code problems}.
     */
    public static List<Column> applyOverrides(List<Column> base, JsonNode overrides, List<String> problems) {
        if (overrides == null || overrides.isNull()) {
            return base;
        }
        if (!overrides.isArray()) {
            problems.add("columns must be an array");
            return base;
        }
        List<Column> result = new ArrayList<>(base);
        for (int i = 0; i < overrides.size(); i++) {
            JsonNode o = overrides.get(i);
            String where = "columns[" + i + "]";
            if (!o.isObject()) {
                problems.add(where + " must be an object");
                continue;
            }
            String name = string(o, "source_name", where, true, problems);
            if (name == null) {
                continue;
            }
            int idx = -1;
            for (int j = 0; j < result.size(); j++) {
                if (result.get(j).sourceName().equals(name)) {
                    idx = j;
                }
            }
            if (idx < 0) {
                problems.add(where + ".source_name is not a column of this suggestion: " + name);
                continue;
            }
            // Re-parse the merged column with the same strict rules as a new one.
            Map<String, Object> merged = toMap(result.get(idx));
            for (var e : o.properties()) {
                if (!e.getKey().equals("source_name") && !e.getValue().isNull()) {
                    merged.put(e.getKey(), e.getValue());
                }
            }
            JsonNode mergedNode = new tools.jackson.databind.json.JsonMapper().valueToTree(merged);
            Column c = parseColumn(mergedNode, where, problems);
            if (c != null) {
                result.set(idx, c);
            }
        }
        return result;
    }

    /** The JSON form of a column, in a stable key order. Omits format and confidence when not set. */
    public static Map<String, Object> toMap(Column c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("source_name", c.sourceName());
        m.put("meaning", c.meaning());
        m.put("type", c.type().json());
        if (c.format() != null) {
            m.put("format", c.format().text());
        }
        m.put("can_be_empty", c.canBeEmpty());
        m.put("part_of_id", c.partOfId());
        m.put("empty_values", c.emptyValues());
        if (c.confidence() != null) {
            m.put("confidence", c.confidence());
        }
        return m;
    }

    public static List<Map<String, Object>> toMaps(List<Column> columns) {
        return columns.stream().map(DesignJson::toMap).toList();
    }

    // ---- field readers -------------------------------------------------------------------------------

    private static String string(JsonNode n, String field, String where, boolean required, List<String> problems) {
        JsonNode v = n.get(field);
        if (v == null || v.isNull()) {
            if (required) {
                problems.add(where + "." + field + " is required");
            }
            return null;
        }
        if (!v.isString()) {
            problems.add(where + "." + field + " must be a string");
            return null;
        }
        return v.stringValue();
    }

    private static Boolean bool(JsonNode n, String field, String where, boolean required, List<String> problems) {
        JsonNode v = n.get(field);
        if (v == null || v.isNull()) {
            if (required) {
                problems.add(where + "." + field + " is required");
            }
            return null;
        }
        if (!v.isBoolean()) {
            problems.add(where + "." + field + " must be true or false");
            return null;
        }
        return v.booleanValue();
    }

    private static List<String> emptyValues(JsonNode n, String where, List<String> problems) {
        JsonNode v = n.get("empty_values");
        if (v == null || v.isNull()) {
            return List.of();
        }
        if (!v.isArray()) {
            problems.add(where + ".empty_values must be an array of strings");
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (JsonNode item : v) {
            if (!item.isString()) {
                problems.add(where + ".empty_values must contain only strings");
                return List.of();
            }
            out.add(item.stringValue());
        }
        return out;
    }

    private static Double confidence(JsonNode n, String where, List<String> problems) {
        JsonNode v = n.get("confidence");
        if (v == null || v.isNull()) {
            return null;
        }
        if (!v.isNumber()) {
            problems.add(where + ".confidence must be a number");
            return null;
        }
        double d = v.doubleValue();
        if (d < 0 || d > 1) {
            problems.add(where + ".confidence must be between 0 and 1");
            return null;
        }
        return d;
    }
}
