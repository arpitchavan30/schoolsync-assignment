package com.arpit.schoolsync.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class SuggestionCheckerTest {

    private static CheckResult find(List<CheckResult> rs, CheckName n, String column) {
        return rs.stream().filter(r -> r.check() == n && java.util.Objects.equals(r.column(), column))
                .findFirst().orElse(null);
    }

    private static List<CheckResult> run(List<Column> cols, String[]... rows) {
        SuggestionChecker c = new SuggestionChecker(cols);
        int n = 1;
        for (String[] r : rows) {
            c.accept("f.csv", n++, r);
        }
        return c.results();
    }

    @Test
    void columnThatAppearsInNoRowFails() {
        List<CheckResult> rs = run(List.of(Cols.text("A", "other"), Cols.text("Ghost", "remarks")),
                new String[] {"x", null}, new String[] {"y", null});
        assertTrue(find(rs, CheckName.COLUMN_EXISTS, "A").passed());
        CheckResult ghost = find(rs, CheckName.COLUMN_EXISTS, "Ghost");
        assertFalse(ghost.passed());
        assertEquals(1, ghost.checked());
        assertEquals(1, ghost.failed());
    }

    @Test
    void typeCastToleratesOneInAThousand() {
        Column marks = Cols.of("Marks", "marks", ColumnType.INTEGER);
        SuggestionChecker ok = new SuggestionChecker(List.of(marks));
        for (int i = 1; i <= 1000; i++) {
            ok.accept("f", i, new String[] {i == 3 ? "AB" : String.valueOf(i)});
        }
        CheckResult atLimit = find(ok.results(), CheckName.TYPE_CAST, "Marks");
        assertTrue(atLimit.passed(), "exactly 1 in 1,000 is allowed");
        assertEquals(1000, atLimit.checked());
        assertEquals(1, atLimit.failed());

        SuggestionChecker bad = new SuggestionChecker(List.of(marks));
        for (int i = 1; i <= 1000; i++) {
            bad.accept("f", i, new String[] {i <= 2 ? "AB" : String.valueOf(i)});
        }
        assertFalse(find(bad.results(), CheckName.TYPE_CAST, "Marks").passed());
    }

    @Test
    void absentMarksAreCountedAndEmptyValuesAreNotFailures() {
        // The green_valley exam_marks case: 160 "AB" in 20,000 is 0.8%.
        Column marks = Cols.of("Marks", "marks", ColumnType.INTEGER);
        SuggestionChecker c = new SuggestionChecker(List.of(marks));
        for (int i = 1; i <= 20000; i++) {
            c.accept("m.xlsx", i, new String[] {i % 125 == 0 ? "AB" : "50"});
        }
        CheckResult cast = find(c.results(), CheckName.TYPE_CAST, "Marks");
        assertEquals(20000, cast.checked());
        assertEquals(160, cast.failed());
        assertEquals(0.008, cast.failureRate(), 1e-12);
        assertFalse(cast.passed());

        // With "AB" declared as an empty value the same data passes and "AB" is not checked.
        SuggestionChecker fixed = new SuggestionChecker(List.of(Cols.optional(Cols.withEmpty(marks, "AB"))));
        for (int i = 1; i <= 20000; i++) {
            fixed.accept("m.xlsx", i, new String[] {i % 125 == 0 ? "AB" : "50"});
        }
        CheckResult after = find(fixed.results(), CheckName.TYPE_CAST, "Marks");
        assertTrue(after.passed());
        assertEquals(19840, after.checked());
    }

    @Test
    void sampleRowsAreTheFirstTenFailingRowsLowestFirst() {
        Column n = Cols.of("N", "marks", ColumnType.INTEGER);
        SuggestionChecker c = new SuggestionChecker(List.of(n));
        for (int i = 1; i <= 30; i++) {
            c.accept("f", i, new String[] {"x"});
        }
        List<RowRef> samples = find(c.results(), CheckName.TYPE_CAST, "N").sampleRows();
        assertEquals(10, samples.size());
        assertEquals(new RowRef("f", 1), samples.get(0));
        assertEquals(new RowRef("f", 10), samples.get(9));
    }

    @Test
    void leadingZerosFailOnIdsTypedAsNumbers() {
        Column roll = Cols.id(Cols.of("Roll_No", "student_id", ColumnType.INTEGER));
        List<CheckResult> rs = run(List.of(roll), new String[] {"000001"}, new String[] {"000002"}, new String[] {"0"});
        CheckResult z = find(rs, CheckName.LEADING_ZEROS, "Roll_No");
        assertFalse(z.passed());
        assertEquals(2, z.failed());
        assertEquals(3, z.checked());
    }

    @Test
    void leadingZerosAreFineWhenTheIdIsText() {
        Column roll = Cols.id(Cols.text("Roll_No", "student_id"));
        List<CheckResult> rs = run(List.of(roll), new String[] {"000001"});
        assertEquals(null, find(rs, CheckName.LEADING_ZEROS, "Roll_No"));
        assertEquals(null, find(rs, CheckName.TYPE_CAST, "Roll_No"));
    }

    @Test
    void ambiguousDatesFailOnlyWhenEveryValueIsAmbiguous() {
        Column d = Cols.date("D", "date", DateFormat.DMY_SLASH);
        // All on or before the 12th: nothing shows which order is right.
        List<CheckResult> all = run(List.of(d), new String[] {"01/02/2026"}, new String[] {"05/06/2026"});
        CheckResult a = find(all, CheckName.DATE_AMBIGUOUS, "D");
        assertFalse(a.passed());
        assertEquals(2, a.checked());
        assertEquals(2, a.failed());
        // One value on the 13th or later settles it.
        List<CheckResult> mixed = run(List.of(d), new String[] {"01/02/2026"}, new String[] {"25/06/2026"});
        assertTrue(find(mixed, CheckName.DATE_AMBIGUOUS, "D").passed());
        assertEquals(1, find(mixed, CheckName.DATE_AMBIGUOUS, "D").failed());
    }

    @Test
    void ambiguityIgnoresValuesThatDoNotConvertAndUnambiguousFormats() {
        Column d = Cols.date("D", "date", DateFormat.DMY_SLASH);
        List<CheckResult> rs = run(List.of(d), new String[] {"01/02/2026"}, new String[] {"31/02/2026"}, new String[] {"junk"});
        CheckResult a = find(rs, CheckName.DATE_AMBIGUOUS, "D");
        assertEquals(1, a.checked());
        assertFalse(a.passed());
        assertEquals(2, find(rs, CheckName.TYPE_CAST, "D").failed());

        Column iso = Cols.date("D", "date", DateFormat.YMD_DASH);
        assertEquals(null, find(run(List.of(iso), new String[] {"2026-02-01"}), CheckName.DATE_AMBIGUOUS, "D"));
    }

    @Test
    void notEmptyCountsMissingBlankAndListedValues() {
        Column score = Cols.withEmpty(Cols.of("Score", "marks", ColumnType.INTEGER), "NA");
        List<CheckResult> rs = run(List.of(score),
                new String[] {"40"}, new String[] {""}, new String[] {"  "}, new String[] {null}, new String[] {"NA"});
        CheckResult n = find(rs, CheckName.NOT_EMPTY, "Score");
        assertFalse(n.passed());
        assertEquals(5, n.checked());
        assertEquals(4, n.failed());
        assertNotNull(n.sampleRows());
        assertEquals(2, n.sampleRows().get(0).sourceRow());
    }

    @Test
    void columnsThatMayBeEmptyGetNoNotEmptyCheck() {
        List<CheckResult> rs = run(List.of(Cols.optional(Cols.text("House", "house"))), new String[] {""});
        assertEquals(null, find(rs, CheckName.NOT_EMPTY, "House"));
    }

    @Test
    void idMustBePresent() {
        List<CheckResult> rs = run(List.of(Cols.text("A", "other")), new String[] {"x"});
        CheckResult p = find(rs, CheckName.ID_PRESENT, null);
        assertFalse(p.passed());
        assertEquals(null, find(rs, CheckName.ID_UNIQUE, null), "id checks are reported only with an ID");
        assertEquals(null, find(rs, CheckName.ID_NOT_EMPTY, null));
    }

    @Test
    void idUniqueCountsRepeatsAfterTheFirstAndSkipsEmptyIds() {
        Column roll = Cols.id(Cols.text("Roll", "student_id"));
        Column sec = Cols.id(Cols.text("Sec", "section"));
        List<CheckResult> rs = run(List.of(roll, sec),
                new String[] {"1", "A"},
                new String[] {"1", "B"},   // different section: unique
                new String[] {"1", "A"},   // repeat of row 1
                new String[] {"", "A"},    // empty ID: counted by id_not_empty only
                new String[] {"1", "A"});  // repeat again
        CheckResult u = find(rs, CheckName.ID_UNIQUE, null);
        assertFalse(u.passed());
        assertEquals(4, u.checked());
        assertEquals(2, u.failed());
        assertEquals(List.of(new RowRef("f.csv", 3), new RowRef("f.csv", 5)), u.sampleRows());
        CheckResult e = find(rs, CheckName.ID_NOT_EMPTY, null);
        assertFalse(e.passed());
        assertEquals(1, e.failed());
        assertEquals(5, e.checked());
    }

    @Test
    void idKeysDoNotCollideAcrossColumnBoundaries() {
        Column a = Cols.id(Cols.text("A", "student_id"));
        Column b = Cols.id(Cols.text("B", "section"));
        List<CheckResult> rs = run(List.of(a, b), new String[] {"ab", "c"}, new String[] {"a", "bc"});
        assertTrue(find(rs, CheckName.ID_UNIQUE, null).passed());
    }

    @Test
    void checksComeInColumnOrderThenTableChecks() {
        Column roll = Cols.id(Cols.of("Roll", "student_id", ColumnType.INTEGER));
        Column name = Cols.text("Name", "student_name");
        List<CheckResult> rs = run(List.of(roll, name), new String[] {"1", "A"});
        List<String> order = rs.stream().map(r -> r.check().json() + ":" + r.column()).toList();
        assertEquals(List.of(
                "column_exists:Roll", "type_cast:Roll", "leading_zeros:Roll", "not_empty:Roll",
                "column_exists:Name", "not_empty:Name",
                "id_present:null", "id_not_empty:null", "id_unique:null"), order);
    }

    @Test
    void failureRateIsZeroWhenNothingWasChecked() {
        List<CheckResult> rs = run(List.of(Cols.of("N", "marks", ColumnType.INTEGER)), new String[] {null});
        assertEquals(0.0, find(rs, CheckName.TYPE_CAST, "N").failureRate());
    }
}
