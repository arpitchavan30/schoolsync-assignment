package com.arpit.schoolsync.domain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What changed between the latest saved version and a new design, matching columns by source_name,
 * and whether that change needs a person.
 *
 * @param type null when the design is identical to the latest version (nothing changed)
 */
public record VersionDiff(ChangeType type, boolean needsPerson) {

    public static VersionDiff compute(List<Column> latest, List<Column> next) {
        if (latest == null) {
            return new VersionDiff(ChangeType.FIRST_VERSION, false);
        }
        Map<String, Column> oldByName = byName(latest);
        Map<String, Column> newByName = byName(next);

        List<Column> removed = new ArrayList<>();
        List<Column> added = new ArrayList<>();
        List<Column> widened = new ArrayList<>();
        boolean otherChange = false;
        for (Column o : latest) {
            Column n = newByName.get(o.sourceName());
            if (n == null) {
                removed.add(o);
            } else if (!o.sameDesignAs(n)) {
                if (isOnlyWidening(o, n)) {
                    widened.add(n);
                } else {
                    otherChange = true;
                }
            }
        }
        for (Column n : next) {
            if (!oldByName.containsKey(n.sourceName())) {
                added.add(n);
            }
        }

        if (removed.isEmpty() && added.isEmpty() && widened.isEmpty() && !otherChange) {
            return new VersionDiff(null, false); // identical design
        }

        ChangeType type;
        String renameFrom = null;
        String renameTo = null;
        if (otherChange) {
            type = ChangeType.OTHER;
        } else if (removed.isEmpty() && widened.isEmpty()) {
            type = ChangeType.COLUMN_ADDED;
        } else if (added.isEmpty() && widened.isEmpty()) {
            type = ChangeType.COLUMN_REMOVED;
        } else if (widened.isEmpty() && removed.size() == 1 && added.size() == 1
                && removed.get(0).meaning().equals(added.get(0).meaning())
                && removed.get(0).type() == added.get(0).type()) {
            type = ChangeType.COLUMN_RENAMED;
            renameFrom = removed.get(0).sourceName();
            renameTo = added.get(0).sourceName();
        } else if (removed.isEmpty() && added.isEmpty()) {
            type = ChangeType.TYPE_WIDENED;
        } else {
            type = ChangeType.OTHER;
        }

        boolean needs = type == ChangeType.OTHER;
        if (type == ChangeType.COLUMN_REMOVED && removed.stream().anyMatch(c -> !c.canBeEmpty())) {
            needs = true;
        }
        if (!idSet(latest, renameFrom, renameTo).equals(idSet(next, null, null))) {
            needs = true; // the set of ID columns changed
        }
        return new VersionDiff(type, needs);
    }

    private static boolean isOnlyWidening(Column o, Column n) {
        return o.type() == ColumnType.INTEGER && n.type() == ColumnType.DECIMAL
                && o.sameDesignAs(new Column(n.sourceName(), n.meaning(), ColumnType.INTEGER, null,
                        n.canBeEmpty(), n.partOfId(), n.emptyValues(), n.confidence()));
    }

    private static Map<String, Column> byName(List<Column> cols) {
        Map<String, Column> m = new HashMap<>();
        for (Column c : cols) {
            m.put(c.sourceName(), c);
        }
        return m;
    }

    /** The names of the ID columns; a renamed ID column keeps its place in the set. */
    private static Set<String> idSet(List<Column> cols, String renameFrom, String renameTo) {
        Set<String> ids = new HashSet<>();
        for (Column c : cols) {
            if (c.partOfId()) {
                ids.add(c.sourceName().equals(renameFrom) ? renameTo : c.sourceName());
            }
        }
        return ids;
    }
}
