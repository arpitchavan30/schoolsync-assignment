package com.arpit.schoolsync.it;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/** Builders and loaders for suggestions, like col() and load_suggestion() in kit.py. */
final class Suggestions {

    private Suggestions() {}

    static Map<String, Object> col(String source, String meaning, String type, boolean empty, boolean pid) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("source_name", source);
        m.put("meaning", meaning);
        m.put("type", type);
        m.put("can_be_empty", empty);
        m.put("part_of_id", pid);
        m.put("confidence", 0.9);
        return m;
    }

    static Map<String, Object> text(String source, String meaning) {
        return col(source, meaning, "text", false, false);
    }

    static Map<String, Object> id(String source, String meaning) {
        return col(source, meaning, "text", false, true);
    }

    static Map<String, Object> with(Map<String, Object> col, String key, Object value) {
        Map<String, Object> m = new LinkedHashMap<>(col);
        m.put(key, value);
        return m;
    }

    /** The columns of suggestions/term_N/<tenant>_<dataset>.json as maps. */
    static List<Map<String, Object>> load(int term, String tenant, String dataset) {
        try {
            JsonNode n = Api.MAPPER.readTree(Files.readString(Path.of("suggestions/term_" + term + "/" + tenant + "_" + dataset + ".json")));
            List<Map<String, Object>> cols = new ArrayList<>();
            for (JsonNode c : n.get("columns")) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = Api.MAPPER.treeToValue(c, Map.class);
                cols.add(m);
            }
            return cols;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The approvals a person would make for the term 1 suggestions that need review (conftest.py TERM1_FIXES). */
    static List<Map<String, Object>> term1Fixes(String tenant, String dataset) {
        return switch (tenant + "/" + dataset) {
            case "green_valley/students" -> List.of(Map.of("source_name", "Roll_No", "type", "text"),
                    Map.of("source_name", "Section", "part_of_id", true));
            case "green_valley/exam_marks" -> List.of(Map.of("source_name", "Marks", "empty_values", List.of("AB")),
                    Map.of("source_name", "Subject", "part_of_id", true),
                    Map.of("source_name", "Exam", "part_of_id", true));
            case "sunrise/classes" -> List.of(Map.of("source_name", "Std", "type", "text"));
            case "sunrise/exam_marks" -> List.of(Map.of("source_name", "Score", "can_be_empty", true));
            default -> List.of();
        };
    }

    /** The check with this name for this column (null column = table check), or null. */
    static JsonNode check(JsonNode result, String name, String column) {
        for (JsonNode c : result.get("checks")) {
            boolean sameColumn = c.get("column").isNull() ? column == null : c.get("column").stringValue().equals(column);
            if (c.get("check").stringValue().equals(name) && sameColumn) {
                return c;
            }
        }
        return null;
    }
}
