package com.arpit.schoolsync.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Rules about a whole table design: its problems and its canonical hash. */
public final class Design {

    public static final Pattern DATASET_NAME = Pattern.compile("^[a-z][a-z0-9_]{0,62}$");

    private Design() {}

    /** Problems that make a design invalid (reported as 422). Empty when it is fine. */
    public static List<String> problems(List<Column> columns) {
        List<String> problems = new ArrayList<>();
        if (columns.isEmpty()) {
            problems.add("columns must contain at least one column");
        }
        Set<String> names = new HashSet<>();
        Set<String> meanings = new HashSet<>();
        for (Column c : columns) {
            if (!names.add(c.sourceName())) {
                problems.add("duplicate source_name: " + c.sourceName());
            }
            if (!meanings.add(c.meaning())) {
                problems.add("duplicate meaning: " + c.meaning());
            }
        }
        return problems;
    }

    /**
     * A hash that is the same for the same design however it was written: column order, AI confidence and
     * the order of empty_values do not matter. Used to make "save the same design twice" one version.
     */
    public static String hash(List<Column> columns) {
        String canonical = columns.stream()
                .sorted(Comparator.comparing(Column::sourceName))
                .map(Design::canonical)
                .collect(Collectors.joining("\n"));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String canonical(Column c) {
        String empties = c.emptySet().stream().sorted().map(Design::lengthPrefixed).collect(Collectors.joining());
        return lengthPrefixed(c.sourceName()) + lengthPrefixed(c.meaning()) + c.type().json()
                + lengthPrefixed(c.format() == null ? "" : c.format().text()) + c.canBeEmpty() + c.partOfId()
                + empties;
    }

    private static String lengthPrefixed(String s) {
        return s.length() + ":" + s + ";";
    }
}
