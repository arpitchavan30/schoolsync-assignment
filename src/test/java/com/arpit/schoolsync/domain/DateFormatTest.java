package com.arpit.schoolsync.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class DateFormatTest {

    @Test
    void parsesEachFormat() {
        assertEquals(LocalDate.of(2026, 7, 5), DateFormat.DMY_SLASH.parseDate("05/07/2026"));
        assertEquals(LocalDate.of(2026, 5, 7), DateFormat.MDY_SLASH.parseDate("05/07/2026"));
        assertEquals(LocalDate.of(2026, 7, 5), DateFormat.DMY_DASH.parseDate("05-07-2026"));
        assertEquals(LocalDate.of(2026, 5, 7), DateFormat.MDY_DASH.parseDate("05-07-2026"));
        assertEquals(LocalDate.of(2026, 7, 5), DateFormat.YMD_DASH.parseDate("2026-07-05"));
        assertEquals(LocalDate.of(2026, 7, 5), DateFormat.DMON_DASH.parseDate("05-Jul-2026"));
    }

    @Test
    void mustMatchTheFormatExactly() {
        assertNull(DateFormat.DMY_SLASH.parseDate("5/7/2026"));      // not zero padded
        assertNull(DateFormat.DMY_SLASH.parseDate("05-07-2026"));    // wrong separator
        assertNull(DateFormat.DMY_SLASH.parseDate("05/07/26"));      // two-digit year
        assertNull(DateFormat.DMY_SLASH.parseDate(" 05/07/2026"));   // callers trim first
        assertNull(DateFormat.DMON_DASH.parseDate("05-JUL-2026"));   // month spelling is exact
        assertNull(DateFormat.YMD_DASH.parseDate("05/07/2026"));
    }

    @Test
    void mustBeARealCalendarDate() {
        assertNull(DateFormat.DMY_SLASH.parseDate("31/02/2026"));
        assertNull(DateFormat.DMY_SLASH.parseDate("29/02/2026"));
        assertNotNull(DateFormat.DMY_SLASH.parseDate("29/02/2028"));
        assertNull(DateFormat.DMY_SLASH.parseDate("29/02/1900")); // not a leap year
        assertNotNull(DateFormat.DMY_SLASH.parseDate("29/02/2000"));
        assertNull(DateFormat.DMY_SLASH.parseDate("00/01/2026"));
        assertNull(DateFormat.DMY_SLASH.parseDate("15/13/2026"));
        assertNull(DateFormat.DMY_SLASH.parseDate("15/06/0000"));
        assertNull(DateFormat.DMON_DASH.parseDate("31-Apr-2026"));
    }

    @Test
    void swappingDayAndMonth() {
        assertTrue(DateFormat.DMY_SLASH.canBeAmbiguous());
        assertFalse(DateFormat.YMD_DASH.canBeAmbiguous());
        assertFalse(DateFormat.DMON_DASH.canBeAmbiguous());
        assertEquals(DateFormat.MDY_SLASH, DateFormat.DMY_SLASH.swapped());
        assertEquals(DateFormat.DMY_DASH, DateFormat.MDY_DASH.swapped());
        // 13/06 can only be day first; 05/06 reads either way.
        assertNull(DateFormat.DMY_SLASH.swapped().parseDate("13/06/2026"));
        assertNotNull(DateFormat.DMY_SLASH.swapped().parseDate("05/06/2026"));
    }

    @Test
    void formatNamesRoundTrip() {
        for (DateFormat f : DateFormat.values()) {
            assertEquals(f, DateFormat.parse(f.text()).orElseThrow());
        }
        assertTrue(DateFormat.parse("dd/mm/yyyy").isEmpty());
    }
}
