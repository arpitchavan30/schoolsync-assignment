package com.arpit.schoolsync.domain;

import java.time.LocalDate;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The six allowed date formats. A value must match the format exactly (fixed widths) and be a real
 * calendar date. {@link #swapped()} gives the day/month-swapped twin used by the ambiguity check.
 */
public enum DateFormat {
    DMY_SLASH("DD/MM/YYYY", "([0-9]{2})/([0-9]{2})/([0-9]{4})", 1, 2, 3),
    MDY_SLASH("MM/DD/YYYY", "([0-9]{2})/([0-9]{2})/([0-9]{4})", 2, 1, 3),
    DMY_DASH("DD-MM-YYYY", "([0-9]{2})-([0-9]{2})-([0-9]{4})", 1, 2, 3),
    MDY_DASH("MM-DD-YYYY", "([0-9]{2})-([0-9]{2})-([0-9]{4})", 2, 1, 3),
    YMD_DASH("YYYY-MM-DD", "([0-9]{4})-([0-9]{2})-([0-9]{2})", 3, 2, 1),
    DMON_DASH("DD-Mon-YYYY", "([0-9]{2})-(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)-([0-9]{4})", 1, 2, 3);

    private static final String MONTHS = "JanFebMarAprMayJunJulAugSepOctNovDec";

    private final String text;
    private final Pattern pattern;
    private final int dayGroup;
    private final int monthGroup;
    private final int yearGroup;

    DateFormat(String text, String regex, int dayGroup, int monthGroup, int yearGroup) {
        this.text = text;
        this.pattern = Pattern.compile(regex);
        this.dayGroup = dayGroup;
        this.monthGroup = monthGroup;
        this.yearGroup = yearGroup;
    }

    public String text() {
        return text;
    }

    public static Optional<DateFormat> parse(String s) {
        for (DateFormat f : values()) {
            if (f.text.equals(s)) {
                return Optional.of(f);
            }
        }
        return Optional.empty();
    }

    /** True for the four day/month formats whose order can be mistaken (slash or dash). */
    public boolean canBeAmbiguous() {
        return this == DMY_SLASH || this == MDY_SLASH || this == DMY_DASH || this == MDY_DASH;
    }

    /** The same text read with day and month swapped; only meaningful when {@link #canBeAmbiguous()}. */
    public DateFormat swapped() {
        return switch (this) {
            case DMY_SLASH -> MDY_SLASH;
            case MDY_SLASH -> DMY_SLASH;
            case DMY_DASH -> MDY_DASH;
            case MDY_DASH -> DMY_DASH;
            default -> this;
        };
    }

    /** The date, or null when the text does not match the format exactly or is not a real date. */
    public LocalDate parseDate(String value) {
        if (value == null) {
            return null;
        }
        Matcher m = pattern.matcher(value);
        if (!m.matches()) {
            return null;
        }
        int year = Integer.parseInt(m.group(yearGroup));
        String monthText = m.group(monthGroup);
        int month = this == DMON_DASH ? MONTHS.indexOf(monthText) / 3 + 1 : Integer.parseInt(monthText);
        int day = Integer.parseInt(m.group(dayGroup));
        return isRealDate(year, month, day) ? LocalDate.of(year, month, day) : null;
    }

    static boolean isRealDate(int year, int month, int day) {
        if (year < 1 || year > 9999 || month < 1 || month > 12 || day < 1) {
            return false;
        }
        return day <= daysInMonth(year, month);
    }

    static int daysInMonth(int year, int month) {
        return switch (month) {
            case 2 -> isLeap(year) ? 29 : 28;
            case 4, 6, 9, 11 -> 30;
            default -> 31;
        };
    }

    private static boolean isLeap(int y) {
        return (y % 4 == 0 && y % 100 != 0) || y % 400 == 0;
    }
}
