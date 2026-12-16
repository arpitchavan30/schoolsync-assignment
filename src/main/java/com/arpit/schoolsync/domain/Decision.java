package com.arpit.schoolsync.domain;

import java.util.List;
import java.util.Locale;

public enum Decision {
    APPROVED, NEEDS_REVIEW, REJECTED;

    public String json() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Rejected when a suggested column appears in no raw row; needs review when any other check fails or
     * the change needs a person; otherwise approved.
     */
    public static Decision decide(List<CheckResult> checks, VersionDiff diff) {
        boolean missingColumn = checks.stream().anyMatch(c -> c.check() == CheckName.COLUMN_EXISTS && !c.passed());
        if (missingColumn) {
            return REJECTED;
        }
        boolean anyFailed = checks.stream().anyMatch(c -> !c.passed());
        return anyFailed || diff.needsPerson() ? NEEDS_REVIEW : APPROVED;
    }

    /** True when every data check passes: what a person's approval still requires. */
    public static boolean dataChecksPass(List<CheckResult> checks) {
        return checks.stream().noneMatch(c -> c.check().isDataCheck() && !c.passed());
    }
}
