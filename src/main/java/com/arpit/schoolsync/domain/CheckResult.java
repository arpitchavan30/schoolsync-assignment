package com.arpit.schoolsync.domain;

import java.util.List;

/** One check outcome with the numbers behind it. {@code column} is null for table checks. */
public record CheckResult(
        CheckName check, String column, boolean passed, long checked, long failed, List<RowRef> sampleRows) {

    public double failureRate() {
        return checked == 0 ? 0.0 : (double) failed / checked;
    }
}
