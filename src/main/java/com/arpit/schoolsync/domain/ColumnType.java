package com.arpit.schoolsync.domain;

import java.util.Locale;
import java.util.Optional;

/** The allowed column types. The JSON spelling is the lower-case name. */
public enum ColumnType {
    TEXT, INTEGER, DECIMAL, DATE, BOOLEAN;

    public String json() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<ColumnType> parse(String s) {
        for (ColumnType t : values()) {
            if (t.json().equals(s)) {
                return Optional.of(t);
            }
        }
        return Optional.empty();
    }

    public boolean isNumeric() {
        return this == INTEGER || this == DECIMAL;
    }
}
