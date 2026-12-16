package com.arpit.schoolsync.domain;

import java.util.Locale;

/** Pure decisions for a join check, from the numbers the database computed. */
public final class JoinRules {

    public static final double SAFE_MATCH_RATE = 0.95;

    public enum Kind {
        ONE_TO_ONE, MANY_TO_ONE, ONE_TO_MANY, MANY_TO_MANY;

        public String json() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private JoinRules() {}

    public static Kind kind(boolean leftUnique, boolean rightUnique) {
        if (leftUnique) {
            return rightUnique ? Kind.ONE_TO_ONE : Kind.ONE_TO_MANY;
        }
        return rightUnique ? Kind.MANY_TO_ONE : Kind.MANY_TO_MANY;
    }

    /** Safe only when no left row would be counted twice and almost every left row finds a partner. */
    public static boolean isSafe(boolean doubleCounts, double matchRate) {
        return !doubleCounts && matchRate >= SAFE_MATCH_RATE;
    }

    public static double matchRate(long leftWithValue, long matched) {
        return leftWithValue == 0 ? 0.0 : (double) matched / leftWithValue;
    }
}
