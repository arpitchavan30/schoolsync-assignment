package com.arpit.schoolsync.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class JoinRulesTest {

    @Test
    void kindFromUniqueness() {
        assertEquals(JoinRules.Kind.ONE_TO_ONE, JoinRules.kind(true, true));
        assertEquals(JoinRules.Kind.MANY_TO_ONE, JoinRules.kind(false, true));
        assertEquals(JoinRules.Kind.ONE_TO_MANY, JoinRules.kind(true, false));
        assertEquals(JoinRules.Kind.MANY_TO_MANY, JoinRules.kind(false, false));
        assertEquals("many_to_one", JoinRules.Kind.MANY_TO_ONE.json());
    }

    @Test
    void safeNeedsNoDoubleCountingAndAHighMatchRate() {
        assertTrue(JoinRules.isSafe(false, 1.0));
        assertTrue(JoinRules.isSafe(false, 0.95));
        assertFalse(JoinRules.isSafe(false, 0.949));
        assertFalse(JoinRules.isSafe(true, 1.0), "a join that double counts is never safe");
    }

    @Test
    void matchRate() {
        assertEquals(0.5, JoinRules.matchRate(10, 5));
        assertEquals(0.0, JoinRules.matchRate(0, 0));
    }
}
