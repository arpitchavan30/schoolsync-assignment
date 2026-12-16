package com.arpit.schoolsync.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class VersionDiffTest {

    private final Column code = Cols.id(Cols.text("Code", "student_id"));
    private final Column marks = Cols.of("Marks", "marks", ColumnType.INTEGER);
    private final Column house = Cols.optional(Cols.text("House", "house"));

    @Test
    void firstVersion() {
        VersionDiff d = VersionDiff.compute(null, List.of(code, marks));
        assertEquals(ChangeType.FIRST_VERSION, d.type());
        assertFalse(d.needsPerson());
    }

    @Test
    void identicalDesignIsNoChange() {
        assertNull(VersionDiff.compute(List.of(code, marks), List.of(marks, code)).type());
    }

    @Test
    void confidenceAndEmptyValueOrderAreNotPartOfTheDesign() {
        Column a = Cols.withEmpty(marks, "AB", "NA");
        Column b = new Column("Marks", "marks", ColumnType.INTEGER, null, false, false, List.of("NA", "AB"), 0.1);
        assertNull(VersionDiff.compute(List.of(code, a), List.of(code, b)).type());
    }

    @Test
    void columnAdded() {
        VersionDiff d = VersionDiff.compute(List.of(code, marks), List.of(code, marks, house));
        assertEquals(ChangeType.COLUMN_ADDED, d.type());
        assertFalse(d.needsPerson());
    }

    @Test
    void addingAnIdColumnNeedsAPerson() {
        VersionDiff d = VersionDiff.compute(List.of(code, marks), List.of(code, marks, Cols.id(Cols.text("Sec", "section"))));
        assertEquals(ChangeType.COLUMN_ADDED, d.type());
        assertTrue(d.needsPerson());
    }

    @Test
    void columnRemoved() {
        VersionDiff optionalGone = VersionDiff.compute(List.of(code, marks, house), List.of(code, marks));
        assertEquals(ChangeType.COLUMN_REMOVED, optionalGone.type());
        assertFalse(optionalGone.needsPerson());
    }

    @Test
    void removingAColumnThatCannotBeEmptyNeedsAPerson() {
        VersionDiff d = VersionDiff.compute(List.of(code, marks), List.of(code));
        assertEquals(ChangeType.COLUMN_REMOVED, d.type());
        assertTrue(d.needsPerson());
    }

    @Test
    void columnRenamedKeepsMeaningAndType() {
        Column renamed = Cols.of("Score", "marks", ColumnType.INTEGER);
        VersionDiff d = VersionDiff.compute(List.of(code, marks), List.of(code, renamed));
        assertEquals(ChangeType.COLUMN_RENAMED, d.type());
        assertFalse(d.needsPerson());
    }

    @Test
    void renamingAnIdColumnKeepsTheIdUnchanged() {
        Column newCode = Cols.id(Cols.text("Admission No", "student_id"));
        VersionDiff d = VersionDiff.compute(List.of(code, marks), List.of(newCode, marks));
        assertEquals(ChangeType.COLUMN_RENAMED, d.type());
        assertFalse(d.needsPerson());
    }

    @Test
    void renameWithADifferentMeaningIsOther() {
        VersionDiff d = VersionDiff.compute(List.of(code, marks), List.of(code, Cols.of("Score", "max_marks", ColumnType.INTEGER)));
        assertEquals(ChangeType.OTHER, d.type());
        assertTrue(d.needsPerson());
    }

    @Test
    void typeWidenedOnlyForIntegerToDecimal() {
        VersionDiff d = VersionDiff.compute(List.of(code, marks), List.of(code, Cols.withType(marks, ColumnType.DECIMAL)));
        assertEquals(ChangeType.TYPE_WIDENED, d.type());
        assertFalse(d.needsPerson());

        VersionDiff narrowed = VersionDiff.compute(List.of(code, Cols.withType(marks, ColumnType.DECIMAL)), List.of(code, marks));
        assertEquals(ChangeType.OTHER, narrowed.type());
        assertTrue(narrowed.needsPerson());

        VersionDiff toText = VersionDiff.compute(List.of(code, marks), List.of(code, Cols.withType(marks, ColumnType.TEXT)));
        assertEquals(ChangeType.OTHER, toText.type());
    }

    @Test
    void wideningTogetherWithAnotherFieldChangeIsOther() {
        Column widenedAndOptional = Cols.optional(Cols.withType(marks, ColumnType.DECIMAL));
        assertEquals(ChangeType.OTHER, VersionDiff.compute(List.of(code, marks), List.of(code, widenedAndOptional)).type());
    }

    @Test
    void anyOtherFieldChangeIsOther() {
        assertEquals(ChangeType.OTHER, VersionDiff.compute(List.of(code, marks), List.of(code, Cols.optional(marks))).type());
        assertEquals(ChangeType.OTHER, VersionDiff.compute(List.of(code, marks), List.of(code, Cols.withEmpty(marks, "AB"))).type());
    }

    @Test
    void changingTheIdSetNeedsAPerson() {
        Column both = Cols.id(marks);
        VersionDiff d = VersionDiff.compute(List.of(code, marks), List.of(code, both));
        assertEquals(ChangeType.OTHER, d.type());
        assertTrue(d.needsPerson());
    }
}
