package com.arpit.schoolsync.domain;

import java.util.Locale;
import java.util.Optional;

public enum ChangeType {
    FIRST_VERSION, COLUMN_ADDED, COLUMN_REMOVED, COLUMN_RENAMED, TYPE_WIDENED, OTHER;

    public String json() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<ChangeType> parse(String s) {
        for (ChangeType t : values()) {
            if (t.json().equals(s)) {
                return Optional.of(t);
            }
        }
        return Optional.empty();
    }
}
