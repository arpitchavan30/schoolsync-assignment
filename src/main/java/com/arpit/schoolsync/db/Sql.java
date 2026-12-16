package com.arpit.schoolsync.db;

import java.util.regex.Pattern;

/**
 * The only place identifiers are turned into SQL text. Table and column names that come from clients are
 * never concatenated: clean tables are named from a sequence (clean_<n>), clean columns are the fixed
 * "meaning" values, and client-supplied names (source_name, dataset) only ever travel as bound parameters.
 * These helpers are the second line of defence: they refuse anything that is not a plain lower-case name.
 */
public final class Sql {

    private static final Pattern IDENTIFIER = Pattern.compile("^[a-z_][a-z0-9_]{0,62}$");
    private static final Pattern CLEAN_TABLE = Pattern.compile("^clean_[0-9]{1,18}$");

    private Sql() {}

    /** A quoted identifier. Throws unless the name is a plain lower-case SQL name. */
    public static String ident(String name) {
        if (name == null || !IDENTIFIER.matcher(name).matches()) {
            throw new IllegalArgumentException("unsafe SQL identifier");
        }
        return "\"" + name + "\"";
    }

    /** A quoted clean-table name. Throws unless it has the exact generated shape clean_<number>. */
    public static String cleanTable(String name) {
        if (name == null || !CLEAN_TABLE.matcher(name).matches()) {
            throw new IllegalArgumentException("unsafe clean table name");
        }
        return "\"" + name + "\"";
    }
}
