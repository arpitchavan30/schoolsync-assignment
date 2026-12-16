package com.arpit.schoolsync.it;

import static org.junit.jupiter.api.Assertions.*;

import com.arpit.schoolsync.db.TestDb;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import tools.jackson.databind.JsonNode;

/** Term 1 designs are saved first, then term 2 files arrive, as in real life. */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Term2IT extends AbstractIT {

    private static boolean term2Loaded;

    private void arrive() throws Exception {
        prepare(1);
        term1Version(GV, "exam_marks");
        term1Version(SR, "students");
        if (!term2Loaded) {
            TestDb.addTerm2();
            term2Loaded = true;
        }
    }

    @Test
    @Order(1)
    void gvMarksWidenToDecimal() throws Exception {
        arrive();
        JsonNode r = api(GV).suggest("exam_marks", Suggestions.load(2, GV, "exam_marks"));
        assertEquals("approved", r.get("decision").stringValue(), r.toString());
        JsonNode saved = api(GV).get("/datasets/exam_marks/versions/" + r.get("version").intValue()).body();
        assertEquals("type_widened", saved.get("change_type").stringValue());
    }

    @Test
    @Order(2)
    void sunriseDroppingDobNeedsAPersonThenApproves() throws Exception {
        arrive();
        Api api = api(SR);
        JsonNode r = api.suggest("students", Suggestions.load(2, SR, "students"));
        assertEquals("needs_review", r.get("decision").stringValue(), r.toString());
        assertEquals("column_removed", r.get("change_type").stringValue());
        JsonNode done = api.approve(r.get("suggestion_id").stringValue(), null);
        assertEquals("approved", done.get("decision").stringValue());
        assertEquals("column_removed", done.get("change_type").stringValue());
        JsonNode again = api.suggest("students", Suggestions.load(2, SR, "students"));
        assertEquals(done.get("version").intValue(), again.get("version").intValue());
    }
}
