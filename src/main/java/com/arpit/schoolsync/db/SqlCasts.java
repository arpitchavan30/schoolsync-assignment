package com.arpit.schoolsync.db;

import com.arpit.schoolsync.domain.Casting;
import com.arpit.schoolsync.domain.Column;
import com.arpit.schoolsync.domain.DateFormat;

/**
 * SQL versions of the conversion rules in {@link Casting}, so a build can convert a whole table in one
 * statement. Every expression returns NULL when the value does not convert. Only constants and the
 * expression passed in appear here; no client text is ever spliced in. A database test checks these agree
 * with the Java rules.
 */
public final class SqlCasts {

    private SqlCasts() {}

    /** PostgreSQL type of the clean column. */
    public static String pgType(Column c) {
        return switch (c.type()) {
            case TEXT -> "text";
            case INTEGER -> "bigint";
            case DECIMAL -> "numeric";
            case DATE -> "date";
            case BOOLEAN -> "boolean";
        };
    }

    /** Typed value of {@code v} (a trimmed, non-empty text expression), or NULL if it does not convert. */
    public static String typed(Column c, String v) {
        return switch (c.type()) {
            case TEXT -> v;
            case INTEGER -> "CASE WHEN " + v + " ~ '" + Casting.INTEGER_REGEX + "' THEN " + v + "::bigint END";
            case DECIMAL -> "CASE WHEN " + v + " ~ '" + Casting.DECIMAL_REGEX + "' THEN " + v + "::numeric END";
            case BOOLEAN -> "CASE WHEN lower(" + v + ") IN ('y','yes','true','t','1') THEN true "
                    + "WHEN lower(" + v + ") IN ('n','no','false','f','0') THEN false END";
            case DATE -> date(c.format(), v);
        };
    }

    private static String date(DateFormat f, String v) {
        return switch (f) {
            case DMY_SLASH -> fixed(v, "^[0-9]{2}/[0-9]{2}/[0-9]{4}$", "substr(" + v + ",7,4)", "substr(" + v + ",4,2)", "substr(" + v + ",1,2)");
            case MDY_SLASH -> fixed(v, "^[0-9]{2}/[0-9]{2}/[0-9]{4}$", "substr(" + v + ",7,4)", "substr(" + v + ",1,2)", "substr(" + v + ",4,2)");
            case DMY_DASH -> fixed(v, "^[0-9]{2}-[0-9]{2}-[0-9]{4}$", "substr(" + v + ",7,4)", "substr(" + v + ",4,2)", "substr(" + v + ",1,2)");
            case MDY_DASH -> fixed(v, "^[0-9]{2}-[0-9]{2}-[0-9]{4}$", "substr(" + v + ",7,4)", "substr(" + v + ",1,2)", "substr(" + v + ",4,2)");
            case YMD_DASH -> fixed(v, "^[0-9]{4}-[0-9]{2}-[0-9]{2}$", "substr(" + v + ",1,4)", "substr(" + v + ",6,2)", "substr(" + v + ",9,2)");
            case DMON_DASH -> fixed(v,
                    "^[0-9]{2}-(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)-[0-9]{4}$",
                    "substr(" + v + ",8,4)",
                    "(strpos('JanFebMarAprMayJunJulAugSepOctNovDec', substr(" + v + ",4,3)) + 2) / 3",
                    "substr(" + v + ",1,2)");
        };
    }

    private static String fixed(String v, String regex, String year, String month, String day) {
        return "CASE WHEN " + v + " ~ '" + regex + "' THEN ss_make_date((" + year + ")::int, (" + month + ")::int, ("
                + day + ")::int) END";
    }
}
