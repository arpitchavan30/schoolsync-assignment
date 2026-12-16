package com.arpit.schoolsync.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class CastingTest {

    private static boolean ok(ColumnType t, String v) {
        return Casting.converts(Cols.of("c", "other", t), v);
    }

    @Test
    void trimsSurroundingWhitespaceOnly() {
        assertEquals("a b", Casting.trim("  a b\t\n"));
        assertEquals("", Casting.trim("   "));
        assertNull(Casting.trim(null));
    }

    @Test
    void emptyMeansMissingBlankOrListedValue() {
        Set<String> empties = Set.of("AB");
        assertNull(Casting.valueOrNull(null, empties));
        assertNull(Casting.valueOrNull("   ", empties));
        assertNull(Casting.valueOrNull(" AB ", empties));
        assertEquals("78", Casting.valueOrNull(" 78 ", empties));
        assertEquals("ab", Casting.valueOrNull("ab", empties)); // case-sensitive
    }

    @Test
    void integers() {
        assertTrue(ok(ColumnType.INTEGER, "-12"));
        assertTrue(ok(ColumnType.INTEGER, "0078"));
        assertTrue(ok(ColumnType.INTEGER, "+5"));
        assertFalse(ok(ColumnType.INTEGER, "1,000"));
        assertFalse(ok(ColumnType.INTEGER, "78.5"));
        assertFalse(ok(ColumnType.INTEGER, "AB"));
        assertFalse(ok(ColumnType.INTEGER, "-"));
        assertFalse(ok(ColumnType.INTEGER, "12345678901234567890")); // would not fit a BIGINT
        assertTrue(ok(ColumnType.INTEGER, "0000000000000000000000012"));
    }

    @Test
    void decimals() {
        assertTrue(ok(ColumnType.DECIMAL, "78.5"));
        assertTrue(ok(ColumnType.DECIMAL, ".5"));
        assertTrue(ok(ColumnType.DECIMAL, "100"));
        assertTrue(ok(ColumnType.DECIMAL, "-0.25"));
        assertFalse(ok(ColumnType.DECIMAL, "5."));
        assertFalse(ok(ColumnType.DECIMAL, "1.2.3"));
        assertFalse(ok(ColumnType.DECIMAL, "1,5"));
        assertFalse(ok(ColumnType.DECIMAL, "abc"));
    }

    @Test
    void booleansAreCaseInsensitive() {
        for (String v : new String[] {"y", "Y", "yes", "TRUE", "t", "1", "n", "No", "false", "F", "0"}) {
            assertTrue(ok(ColumnType.BOOLEAN, v), v);
        }
        for (String v : new String[] {"maybe", "2", "yy", "P"}) {
            assertFalse(ok(ColumnType.BOOLEAN, v), v);
        }
    }

    @Test
    void textAlwaysConverts() {
        assertTrue(ok(ColumnType.TEXT, "anything at all; DROP TABLE"));
    }

    @Test
    void leadingZeros() {
        assertTrue(Casting.hasLeadingZero("000123"));
        assertTrue(Casting.hasLeadingZero("07.5"));
        assertTrue(Casting.hasLeadingZero("-007"));
        assertFalse(Casting.hasLeadingZero("0"));
        assertFalse(Casting.hasLeadingZero("0.5"));
        assertFalse(Casting.hasLeadingZero("123"));
        assertFalse(Casting.hasLeadingZero("102"));
    }
}
