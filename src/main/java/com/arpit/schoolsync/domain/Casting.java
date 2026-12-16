package com.arpit.schoolsync.domain;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The conversion rules from openapi.yaml, as plain functions. The build applies the same rules in SQL
 * (see db/SqlCasts); a database test keeps the two in step.
 */
public final class Casting {

    /** Whitespace we trim: space, tab, newline, carriage return, form feed, vertical tab, no-break space. */
    public static final String WHITESPACE = " \t\n\r\f\u000B ";

    // Up to 18 significant digits so the value always fits a BIGINT.
    public static final String INTEGER_REGEX = "^[+-]?0*[0-9]{1,18}$";
    public static final String DECIMAL_REGEX = "^[+-]?([0-9]+(\\.[0-9]+)?|\\.[0-9]+)$";
    public static final Set<String> TRUE_WORDS = Set.of("y", "yes", "true", "t", "1");
    public static final Set<String> FALSE_WORDS = Set.of("n", "no", "false", "f", "0");

    private static final Pattern INTEGER = Pattern.compile(INTEGER_REGEX);
    private static final Pattern DECIMAL = Pattern.compile(DECIMAL_REGEX);
    private static final Pattern LEADING_ZERO = Pattern.compile("^[+-]?0[0-9].*", Pattern.DOTALL);

    private Casting() {}

    /** Trims surrounding whitespace; null stays null. */
    public static String trim(String s) {
        if (s == null) {
            return null;
        }
        int start = 0;
        int end = s.length();
        while (start < end && WHITESPACE.indexOf(s.charAt(start)) >= 0) {
            start++;
        }
        while (end > start && WHITESPACE.indexOf(s.charAt(end - 1)) >= 0) {
            end--;
        }
        return s.substring(start, end);
    }

    /** The trimmed value, or null when the raw value is missing, blank or one of the column's empty values. */
    public static String valueOrNull(String raw, Set<String> emptyValues) {
        String t = trim(raw);
        if (t == null || t.isEmpty() || emptyValues.contains(t)) {
            return null;
        }
        return t;
    }

    /** True if the already-trimmed, non-empty value converts to the column's type. */
    public static boolean converts(Column column, String value) {
        return switch (column.type()) {
            case TEXT -> true;
            case INTEGER -> INTEGER.matcher(value).matches();
            case DECIMAL -> DECIMAL.matcher(value).matches();
            case BOOLEAN -> {
                String v = value.toLowerCase(Locale.ROOT);
                yield TRUE_WORDS.contains(v) || FALSE_WORDS.contains(v);
            }
            case DATE -> column.format().parseDate(value) != null;
        };
    }

    /** A leading zero followed by another digit: 000123, 07.5 (not 0 or 0.5). */
    public static boolean hasLeadingZero(String value) {
        return LEADING_ZERO.matcher(value).matches();
    }
}
