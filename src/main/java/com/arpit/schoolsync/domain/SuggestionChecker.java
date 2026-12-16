package com.arpit.schoolsync.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Runs every check of a suggestion over the raw rows, one row at a time, in (source_file, source_row)
 * order. Pure: it knows nothing about HTTP or the database, so each rule can be tested with a few rows.
 */
public final class SuggestionChecker {

    /** type_cast passes when failures are at most 1 in 1,000 non-empty values. */
    static final int CAST_TOLERANCE_DIVISOR = 1000;
    private static final int MAX_SAMPLES = 10;

    private final List<Column> columns;
    private final List<Set<String>> emptySets = new ArrayList<>();
    private final ColumnStats[] stats;
    private final int[] idIndexes;
    private final Set<String> seenIds = new HashSet<>();

    private long rows;
    private final Counter idEmpty = new Counter();
    private final Counter idUnique = new Counter();
    private long rowsWithFullId;

    private static final class Counter {
        long failed;
        final List<RowRef> samples = new ArrayList<>();

        void hit(String file, int row) {
            failed++;
            if (samples.size() < MAX_SAMPLES) {
                samples.add(new RowRef(file, row));
            }
        }
    }

    private static final class ColumnStats {
        boolean present;
        long nonEmpty;
        final Counter cast = new Counter();
        final Counter zeros = new Counter();
        long dateConverted;
        final Counter ambiguous = new Counter();
        final Counter empty = new Counter();
    }

    public SuggestionChecker(List<Column> columns) {
        this.columns = List.copyOf(columns);
        this.stats = new ColumnStats[columns.size()];
        List<Integer> ids = new ArrayList<>();
        for (int i = 0; i < columns.size(); i++) {
            stats[i] = new ColumnStats();
            emptySets.add(columns.get(i).emptySet());
            if (columns.get(i).partOfId()) {
                ids.add(i);
            }
        }
        this.idIndexes = ids.stream().mapToInt(Integer::intValue).toArray();
    }

    /** @param raw the raw value of each column in column order; null where the key is missing from the row. */
    public void accept(String sourceFile, int sourceRow, String[] raw) {
        rows++;
        boolean anyIdEmpty = false;
        StringBuilder idKey = idIndexes.length > 0 ? new StringBuilder() : null;

        for (int i = 0; i < columns.size(); i++) {
            Column c = columns.get(i);
            ColumnStats s = stats[i];
            if (raw[i] != null) {
                s.present = true;
            }
            String v = Casting.valueOrNull(raw[i], emptySets.get(i));
            if (v == null) {
                if (!c.canBeEmpty()) {
                    s.empty.hit(sourceFile, sourceRow);
                }
                continue;
            }
            s.nonEmpty++;
            if (c.type() != ColumnType.TEXT && !Casting.converts(c, v)) {
                s.cast.hit(sourceFile, sourceRow);
            } else if (c.type() == ColumnType.DATE && c.format().canBeAmbiguous()) {
                s.dateConverted++;
                if (c.format().swapped().parseDate(v) != null) {
                    s.ambiguous.hit(sourceFile, sourceRow);
                }
            }
            if (c.type().isNumeric() && Casting.hasLeadingZero(v)) {
                s.zeros.hit(sourceFile, sourceRow);
            }
        }

        if (idKey != null) {
            for (int i : idIndexes) {
                String v = Casting.valueOrNull(raw[i], emptySets.get(i));
                if (v == null) {
                    anyIdEmpty = true;
                    break;
                }
                idKey.append(v.length()).append(':').append(v).append('|');
            }
            if (anyIdEmpty) {
                idEmpty.hit(sourceFile, sourceRow);
            } else {
                rowsWithFullId++;
                if (!seenIds.add(idKey.toString())) {
                    idUnique.hit(sourceFile, sourceRow);
                }
            }
        }
    }

    public long rows() {
        return rows;
    }

    /** Column checks in column order, then the table checks. */
    public List<CheckResult> results() {
        List<CheckResult> out = new ArrayList<>();
        for (int i = 0; i < columns.size(); i++) {
            Column c = columns.get(i);
            ColumnStats s = stats[i];
            String name = c.sourceName();
            out.add(new CheckResult(CheckName.COLUMN_EXISTS, name, s.present, 1, s.present ? 0 : 1, List.of()));
            if (c.type() != ColumnType.TEXT) {
                boolean ok = s.cast.failed * CAST_TOLERANCE_DIVISOR <= s.nonEmpty;
                out.add(new CheckResult(CheckName.TYPE_CAST, name, ok, s.nonEmpty, s.cast.failed, s.cast.samples));
            }
            if (c.type().isNumeric()) {
                out.add(new CheckResult(CheckName.LEADING_ZEROS, name, s.zeros.failed == 0, s.nonEmpty,
                        s.zeros.failed, s.zeros.samples));
            }
            if (c.type() == ColumnType.DATE && c.format().canBeAmbiguous()) {
                boolean ambiguousEverywhere = s.dateConverted > 0 && s.ambiguous.failed == s.dateConverted;
                out.add(new CheckResult(CheckName.DATE_AMBIGUOUS, name, !ambiguousEverywhere, s.dateConverted,
                        s.ambiguous.failed, s.ambiguous.samples));
            }
            if (!c.canBeEmpty()) {
                out.add(new CheckResult(CheckName.NOT_EMPTY, name, s.empty.failed == 0, rows, s.empty.failed,
                        s.empty.samples));
            }
        }
        boolean hasId = idIndexes.length > 0;
        out.add(new CheckResult(CheckName.ID_PRESENT, null, hasId, 1, hasId ? 0 : 1, List.of()));
        if (hasId) {
            out.add(new CheckResult(CheckName.ID_NOT_EMPTY, null, idEmpty.failed == 0, rows, idEmpty.failed,
                    idEmpty.samples));
            out.add(new CheckResult(CheckName.ID_UNIQUE, null, idUnique.failed == 0, rowsWithFullId,
                    idUnique.failed, idUnique.samples));
        }
        return out;
    }
}
