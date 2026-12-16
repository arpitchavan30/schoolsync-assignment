package com.arpit.schoolsync.domain;

import java.util.List;

/** Test helpers for building columns tersely. */
final class Cols {
    private Cols() {}

    static Column text(String name, String meaning) {
        return new Column(name, meaning, ColumnType.TEXT, null, false, false, List.of(), 0.9);
    }

    static Column of(String name, String meaning, ColumnType type) {
        return new Column(name, meaning, type, null, false, false, List.of(), 0.9);
    }

    static Column id(Column c) {
        return new Column(c.sourceName(), c.meaning(), c.type(), c.format(), c.canBeEmpty(), true, c.emptyValues(), c.confidence());
    }

    static Column optional(Column c) {
        return new Column(c.sourceName(), c.meaning(), c.type(), c.format(), true, c.partOfId(), c.emptyValues(), c.confidence());
    }

    static Column withEmpty(Column c, String... values) {
        return new Column(c.sourceName(), c.meaning(), c.type(), c.format(), c.canBeEmpty(), c.partOfId(), List.of(values), c.confidence());
    }

    static Column date(String name, String meaning, DateFormat f) {
        return new Column(name, meaning, ColumnType.DATE, f, false, false, List.of(), 0.9);
    }

    static Column withType(Column c, ColumnType t) {
        return new Column(c.sourceName(), c.meaning(), t, c.format(), c.canBeEmpty(), c.partOfId(), c.emptyValues(), c.confidence());
    }
}
