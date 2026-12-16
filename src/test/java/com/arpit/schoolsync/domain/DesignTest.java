package com.arpit.schoolsync.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class DesignTest {

    private final Column a = Cols.id(Cols.text("A", "student_id"));
    private final Column b = Cols.of("B", "marks", ColumnType.INTEGER);

    @Test
    void sameDesignHashesTheSameWhateverTheOrder() {
        assertEquals(Design.hash(List.of(a, b)), Design.hash(List.of(b, a)));
    }

    @Test
    void hashIgnoresConfidence() {
        Column b2 = new Column("B", "marks", ColumnType.INTEGER, null, false, false, List.of(), 0.1);
        assertEquals(Design.hash(List.of(a, b)), Design.hash(List.of(a, b2)));
    }

    @Test
    void anyRealChangeChangesTheHash() {
        String base = Design.hash(List.of(a, b));
        assertNotEquals(base, Design.hash(List.of(a, Cols.withType(b, ColumnType.DECIMAL))));
        assertNotEquals(base, Design.hash(List.of(a, Cols.optional(b))));
        assertNotEquals(base, Design.hash(List.of(a, Cols.withEmpty(b, "AB"))));
        assertNotEquals(base, Design.hash(List.of(a)));
        assertNotEquals(base, Design.hash(List.of(a, Cols.of("B", "max_marks", ColumnType.INTEGER))));
    }

    @Test
    void boundariesBetweenFieldsCannotBeFaked() {
        Column x = Cols.text("ab", "other");
        Column y = Cols.text("a", "other");
        assertNotEquals(Design.hash(List.of(x)), Design.hash(List.of(y)));
    }

    @Test
    void problemsListDuplicates() {
        assertTrue(Design.problems(List.of(a, b)).isEmpty());
        assertTrue(Design.problems(List.of(a, Cols.text("A", "marks"))).stream().anyMatch(p -> p.contains("source_name")));
        assertTrue(Design.problems(List.of(a, Cols.text("Z", "student_id"))).stream().anyMatch(p -> p.contains("meaning")));
        assertTrue(Design.problems(List.of()).stream().anyMatch(p -> p.contains("at least one")));
    }

    @Test
    void datasetNamePattern() {
        assertTrue(Design.DATASET_NAME.matcher("exam_marks").matches());
        assertTrue(Design.DATASET_NAME.matcher("zz_t_ab12").matches());
        assertEquals(false, Design.DATASET_NAME.matcher("Exam").matches());
        assertEquals(false, Design.DATASET_NAME.matcher("1abc").matches());
        assertEquals(false, Design.DATASET_NAME.matcher("a; drop table x").matches());
        assertEquals(false, Design.DATASET_NAME.matcher("a".repeat(64)).matches());
    }
}
