package com.arpit.schoolsync.it;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class Term1IT extends AbstractIT {

    @BeforeAll
    static void data() throws Exception {
        prepare(1);
    }

    @Test
    void gvStudentsNeedsReviewWithLeadingZerosAndDuplicate() {
        JsonNode r = api(GV).suggest("students", Suggestions.load(1, GV, "students"));
        assertEquals("needs_review", r.get("decision").stringValue());
        assertEquals(2001, Suggestions.check(r, "leading_zeros", "Roll_No").get("failed").intValue());
        JsonNode dup = Suggestions.check(r, "id_unique", null);
        if (dup == null) dup = Suggestions.check(r, "id_unique", "Roll_No");
        assertEquals(1, dup.get("failed").intValue());
        assertEquals(418, dup.get("sample_rows").get(0).get("source_row").intValue());
    }

    @Test
    void gvAttendanceApprovedAndBuilt() {
        Built b = built(GV, "attendance");
        assertEquals(250000, b.job().get("rows_received").longValue());
        assertEquals(249875, b.job().get("rows_loaded").longValue());
        assertEquals(125, b.job().get("rows_rejected").longValue());
        List<JsonNode> rej = api(GV).all("attendance", b.version(), true);
        assertEquals(125, rej.size());
        assertTrue(rej.stream().allMatch(x -> x.get("column").stringValue().equals("Date")
                && x.get("reason").stringValue().equals("cannot_convert")));
    }

    @Test
    void buildingTwiceDoesNotDuplicate() throws Exception {
        List<Map<String, String>> rows = new java.util.ArrayList<>();
        for (int i = 1; i <= 1000; i++) rows.add(Map.of("ID", "" + i, "N", i == 7 ? "x" : "" + i));
        String ds = makeDataset(GV, rows);
        Api api = api(GV);
        JsonNode s = api.suggest(ds, List.of(Suggestions.id("ID", "student_id"),
                Suggestions.col("N", "marks", "integer", false, false)));
        assertEquals("approved", s.get("decision").stringValue(), s.toString());
        for (int k = 0; k < 2; k++) {
            JsonNode job = api.build(ds, s.get("version").intValue());
            assertEquals(999, job.get("rows_loaded").longValue());
            assertEquals(1, job.get("rows_rejected").longValue());
        }
        assertEquals(999, api.all(ds, s.get("version").intValue(), false).size());
    }

    @Test
    void hostileColumnAndDatasetNamesAreHarmless() throws Exception {
        String evil = "marks\"; DROP TABLE raw_records; --";
        String ds = makeDataset(GV, List.of(Map.of(evil, "5", "ID", "1")));
        Api api = api(GV);
        JsonNode s = api.suggest(ds, List.of(Suggestions.id("ID", "student_id"),
                Suggestions.col(evil, "marks", "integer", false, false)));
        assertEquals("approved", s.get("decision").stringValue(), s.toString());
        api.build(ds, s.get("version").intValue());
        assertEquals(1, api.all(ds, s.get("version").intValue(), false).size());
        assertTrue(countRaw(GV, ds) > 0);
        // hostile dataset name is rejected as invalid, and bad meanings too
        assertEquals(422, api.post("/suggestions", Map.of("tenant_id", GV, "dataset", "x; drop table raw_records",
                "columns", List.of(Suggestions.id("ID", "student_id")))).status());
        assertEquals(422, api.post("/suggestions", Map.of("tenant_id", GV, "dataset", ds,
                "columns", List.of(Suggestions.id("ID", "student_id\"; drop")))).status());
    }

    @Test
    void tenantIsolation() {
        Api gv = api(GV);
        Api sr = api(SR);
        JsonNode s = gv.suggest("attendance", Suggestions.load(1, GV, "attendance"));
        String id = s.get("suggestion_id").stringValue();
        // other tenant cannot see the suggestion, even through its own path
        assertEquals(404, sr.get("/suggestions/" + id).status());
        assertEquals(404, sr.post("/suggestions/" + id + "/approve", Map.of()).status());
        // a key used on another tenant's path is 404, no key / bad key is 401
        assertEquals(404, apiWithKey(GV, Api.keys().get(SR)).get("/suggestions/" + id).status());
        assertEquals(401, apiWithKey(GV, null).get("/suggestions/" + id).status());
        assertEquals(401, apiWithKey(GV, "nope").get("/suggestions/" + id).status());
    }

    @Test
    void joinsMatchPublicExpectations() {
        built(SR, "students");
        built(SR, "exam_marks");
        JsonNode j = api(SR).join("exam_marks", "student_id", "students", "student_id").body();
        assertEquals("many_to_one", j.get("kind").stringValue());
        assertEquals("safe", j.get("decision").stringValue());
        assertEquals(1.0, j.get("match_rate").doubleValue(), 1e-9);
        built(GV, "students");
        built(GV, "exam_marks");
        JsonNode g = api(GV).join("exam_marks", "student_id", "students", "student_id").body();
        assertFalse(g.get("right_unique").booleanValue());
        assertTrue(g.get("double_counts").booleanValue());
        assertEquals("unsafe", g.get("decision").stringValue());
    }

    @Test
    void sunriseAttendanceFirstRowAndPaging() {
        Built b = built(SR, "attendance");
        Api api = api(SR);
        Api.Resp r = api.get("/datasets/attendance/rows?limit=3");
        JsonNode first = r.body().get("rows").get(0);
        assertEquals("Sunrise Attendance Jun-Nov.csv", first.get("source_file").stringValue());
        assertEquals(1, first.get("source_row").intValue());
        assertEquals("2026-06-15", first.get("date").stringValue());
        assertTrue(first.get("attendance_status").booleanValue());
        Api.Resp r2 = api.get("/datasets/attendance/rows?limit=3&cursor=" + r.body().get("next_cursor").stringValue());
        assertEquals(4, r2.body().get("rows").get(0).get("source_row").intValue());
        assertTrue(b.version() >= 1);
    }

    @Test
    void errorsAreProblemJson() {
        Api.Resp r = api(GV).get("/datasets/nope_ds/versions");
        assertEquals(404, r.status());
        assertTrue(r.contentType().startsWith("application/problem+json"));
        assertEquals(422, api(GV).get("/datasets/attendance/rows?limit=0").status() == 422 ? 422 : 0);
    }
}
