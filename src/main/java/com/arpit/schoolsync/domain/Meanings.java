package com.arpit.schoolsync.domain;

import java.util.List;
import java.util.Set;

/** The fixed list of column meanings from openapi.yaml. These are also the clean-table column names. */
public final class Meanings {

    public static final List<String> ALL = List.of(
            "student_id", "student_name", "class", "section", "date_of_birth", "admission_date", "house",
            "class_teacher", "room", "class_strength", "date", "attendance_status", "subject", "exam",
            "exam_date", "marks", "max_marks", "remarks", "other");

    private static final Set<String> SET = Set.copyOf(ALL);

    private Meanings() {}

    public static boolean isValid(String s) {
        return s != null && SET.contains(s);
    }
}
