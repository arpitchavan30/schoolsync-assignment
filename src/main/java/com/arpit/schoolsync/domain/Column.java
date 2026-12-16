package com.arpit.schoolsync.domain;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * One column of a table design. {@code emptyValues} are kept as given; comparisons use the trimmed set.
 * {@code format} is set only for date columns.
 */
public record Column(
        String sourceName,
        String meaning,
        ColumnType type,
        DateFormat format,
        boolean canBeEmpty,
        boolean partOfId,
        List<String> emptyValues,
        Double confidence) {

    public Column {
        emptyValues = emptyValues == null ? List.of() : List.copyOf(emptyValues);
        if (type != ColumnType.DATE) {
            format = null;
        }
    }

    /** Values that count as empty after trimming. */
    public Set<String> emptySet() {
        return emptyValues.stream().map(Casting::trim).collect(Collectors.toUnmodifiableSet());
    }

    /** An ID column, or one that must not be empty: an empty value rejects the row at build time. */
    public boolean required() {
        return !canBeEmpty || partOfId;
    }

    /** Same design apart from AI confidence, which is not part of a design. */
    public boolean sameDesignAs(Column o) {
        return sourceName.equals(o.sourceName) && meaning.equals(o.meaning) && type == o.type
                && format == o.format && canBeEmpty == o.canBeEmpty && partOfId == o.partOfId
                && emptySet().equals(o.emptySet());
    }
}
