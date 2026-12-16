package com.arpit.schoolsync.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class DecisionTest {

    private static CheckResult result(CheckName n, boolean passed) {
        return new CheckResult(n, "C", passed, 1, passed ? 0 : 1, List.of());
    }

    private static final VersionDiff NO_PERSON = new VersionDiff(ChangeType.FIRST_VERSION, false);
    private static final VersionDiff PERSON = new VersionDiff(ChangeType.OTHER, true);

    @Test
    void approvedWhenEverythingPasses() {
        assertEquals(Decision.APPROVED,
                Decision.decide(List.of(result(CheckName.COLUMN_EXISTS, true), result(CheckName.TYPE_CAST, true)), NO_PERSON));
    }

    @Test
    void rejectedWhenAColumnAppearsInNoRow() {
        assertEquals(Decision.REJECTED,
                Decision.decide(List.of(result(CheckName.COLUMN_EXISTS, false), result(CheckName.TYPE_CAST, false)), NO_PERSON));
    }

    @Test
    void needsReviewWhenAnyOtherCheckFailsNotRejected() {
        assertEquals(Decision.NEEDS_REVIEW,
                Decision.decide(List.of(result(CheckName.COLUMN_EXISTS, true), result(CheckName.TYPE_CAST, false)), NO_PERSON));
        assertEquals(Decision.NEEDS_REVIEW,
                Decision.decide(List.of(result(CheckName.LEADING_ZEROS, false)), NO_PERSON));
    }

    @Test
    void needsReviewWhenTheChangeNeedsAPerson() {
        assertEquals(Decision.NEEDS_REVIEW, Decision.decide(List.of(result(CheckName.COLUMN_EXISTS, true)), PERSON));
    }

    @Test
    void approvalOnlyRequiresDataChecksToPass() {
        assertTrue(Decision.dataChecksPass(List.of(result(CheckName.LEADING_ZEROS, false), result(CheckName.DATE_AMBIGUOUS, false))));
        for (CheckName n : new CheckName[] {CheckName.COLUMN_EXISTS, CheckName.TYPE_CAST, CheckName.NOT_EMPTY,
                CheckName.ID_UNIQUE, CheckName.ID_NOT_EMPTY, CheckName.ID_PRESENT}) {
            assertFalse(Decision.dataChecksPass(List.of(result(n, false))), n.json());
        }
    }
}
