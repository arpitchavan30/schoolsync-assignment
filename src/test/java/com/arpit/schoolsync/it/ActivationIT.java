package com.arpit.schoolsync.it;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class ActivationIT extends AbstractIT {

    @BeforeAll
    static void data() throws Exception {
        prepare(1);
    }

    private String dataset() throws Exception {
        List<Map<String, String>> rows = new ArrayList<>();
        for (int i = 1; i <= 2000; i++) rows.add(Map.of("ID", "" + i, "N", i == 5 ? "oops" : "" + i, "E", "e" + i));
        return makeDataset(GV, rows);
    }

    private JsonNode saveOrApprove(Api api, String ds, List<Map<String, Object>> cols) {
        JsonNode r = api.suggest(ds, cols);
        if (r.get("decision").stringValue().equals("needs_review")) {
            r = api.approve(r.get("suggestion_id").stringValue(), null);
        }
        assertEquals("approved", r.get("decision").stringValue(), r.toString());
        return r;
    }

    @Test
    void refusesWhenRowsWouldBeLost_thenActivatesAndRollsBack() throws Exception {
        String ds = dataset();
        Api api = api(GV);
        int v1 = saveOrApprove(api, ds, List.of(Suggestions.id("ID", "student_id"),
                Suggestions.text("N", "subject"))).get("version").intValue();
        int v2 = saveOrApprove(api, ds, List.of(Suggestions.id("ID", "student_id"),
                Suggestions.col("N", "marks", "integer", false, false))).get("version").intValue();
        assertNotEquals(v1, v2);

        assertEquals(200, api.post("/datasets/" + ds + "/versions/" + v1 + "/activate", null).status());
        assertEquals(v1, api.get("/datasets/" + ds + "/rows?limit=1").body().get("version").intValue());

        Api.Resp refused = api.post("/datasets/" + ds + "/versions/" + v2 + "/activate", null);
        assertEquals(409, refused.status(), refused.body().toString());
        assertEquals(v1, api.get("/datasets/" + ds + "/rows?limit=1").body().get("version").intValue());

        // no-op activation of the active version, and rollback needs an earlier version
        assertEquals(200, api.post("/datasets/" + ds + "/versions/" + v1 + "/activate", null).status());
        assertEquals(409, api.post("/datasets/" + ds + "/versions/" + v1 + "/rollback", null).status());
        assertEquals(404, api.post("/datasets/" + ds + "/versions/99/activate", null).status());
    }

    @Test
    void activateThenRollback() throws Exception {
        String ds = dataset();
        Api api = api(GV);
        int v1 = saveOrApprove(api, ds, List.of(Suggestions.id("ID", "student_id"),
                Suggestions.text("N", "subject"))).get("version").intValue();
        int v2 = saveOrApprove(api, ds, List.of(Suggestions.id("ID", "student_id"),
                Suggestions.text("N", "subject"), Suggestions.col("E", "remarks", "text", true, false)))
                .get("version").intValue();
        assertEquals(200, api.post("/datasets/" + ds + "/versions/" + v1 + "/activate", null).status());
        Api.Resp r = api.post("/datasets/" + ds + "/versions/" + v2 + "/activate", null);
        assertEquals(200, r.status(), String.valueOf(r.body()));
        assertEquals(v2, api.get("/datasets/" + ds + "/rows?limit=1").body().get("version").intValue());
        assertEquals(200, api.post("/datasets/" + ds + "/versions/" + v2 + "/rollback", null).status());
        assertEquals(v1, api.get("/datasets/" + ds + "/rows?limit=1").body().get("version").intValue());
    }
}
