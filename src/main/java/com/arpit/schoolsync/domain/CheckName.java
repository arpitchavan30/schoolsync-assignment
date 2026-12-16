package com.arpit.schoolsync.domain;

import java.util.Locale;
import java.util.Set;

public enum CheckName {
    COLUMN_EXISTS, TYPE_CAST, LEADING_ZEROS, DATE_AMBIGUOUS, NOT_EMPTY, ID_PRESENT, ID_NOT_EMPTY, ID_UNIQUE;

    /** Checks that find real data problems. Approval is refused while any of these fails. */
    private static final Set<CheckName> DATA_CHECKS =
            Set.of(COLUMN_EXISTS, TYPE_CAST, NOT_EMPTY, ID_UNIQUE, ID_NOT_EMPTY, ID_PRESENT);

    public String json() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Data checks must pass before a person may approve; the others (leading zeros, ambiguous dates) are judgement. */
    public boolean isDataCheck() {
        return DATA_CHECKS.contains(this);
    }
}
