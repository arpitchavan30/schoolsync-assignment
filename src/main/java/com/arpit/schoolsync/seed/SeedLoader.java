package com.arpit.schoolsync.seed;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import javax.sql.DataSource;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Java port of seed/load_seed.py. Each .sql.gz holds one COPY block; for every
 * (tenant, dataset, source_file) found in a file the old rows are deleted and the file's rows are
 * copied in, in one transaction per file. Running it twice is safe.
 */
public class SeedLoader {

    private static final Logger log = LoggerFactory.getLogger(SeedLoader.class);
    static final String HEADER =
            "COPY raw_records (tenant_id, dataset, source_file, source_row, row_data) FROM stdin;";
    private static final String COPY_SQL =
            "COPY raw_records (tenant_id, dataset, source_file, source_row, row_data) FROM STDIN";

    private final DataSource dataSource;

    public SeedLoader(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public void load(Path seedDir, int term) throws IOException, SQLException {
        Path folder = term == 1 ? seedDir : seedDir.resolve("term_2");
        List<Path> files;
        try (Stream<Path> s = Files.list(folder)) {
            files = s.filter(p -> p.getFileName().toString().endsWith(".sql.gz")).sorted().toList();
        }
        if (files.isEmpty()) {
            throw new IllegalStateException("No seed files in " + folder);
        }
        log.info("Loading term {} seed data from {}", term, folder);
        for (Path f : files) {
            loadFile(f);
        }
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
            st.execute("ANALYZE raw_records");
        }
    }

    private void loadFile(Path file) throws IOException, SQLException {
        long t0 = System.nanoTime();
        // Pass 1: which (tenant, dataset, source_file) does the file replace?
        TreeSet<List<String>> keys = new TreeSet<>((a, b) -> String.join("\t", a).compareTo(String.join("\t", b)));
        long rows = 0;
        try (BufferedReader in = open(file)) {
            skipToData(in, file);
            for (String line = in.readLine(); line != null && !line.equals("\\."); line = in.readLine()) {
                String[] p = line.split("\t", 4);
                keys.add(List.of(p[0], p[1], p[2]));
                rows++;
            }
        }
        // Pass 2: delete and copy in one transaction.
        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement del = c.prepareStatement(
                        "DELETE FROM raw_records WHERE tenant_id = ? AND dataset = ? AND source_file = ?")) {
                    for (List<String> k : keys) {
                        del.setString(1, k.get(0));
                        del.setString(2, k.get(1));
                        del.setString(3, k.get(2));
                        del.executeUpdate();
                    }
                }
                copy(c, file);
                c.commit();
            } catch (IOException | SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
        log.info("{}: {} rows from {} source files ({} ms)", file.getFileName(), rows, keys.size(),
                (System.nanoTime() - t0) / 1_000_000);
    }

    private void copy(Connection c, Path file) throws IOException, SQLException {
        CopyIn copy = c.unwrap(PGConnection.class).getCopyAPI().copyIn(COPY_SQL);
        try (BufferedReader in = open(file)) {
            skipToData(in, file);
            ByteArrayOutputStream buf = new ByteArrayOutputStream(1 << 16);
            for (String line = in.readLine(); line != null && !line.equals("\\."); line = in.readLine()) {
                buf.writeBytes((line + "\n").getBytes(StandardCharsets.UTF_8));
                if (buf.size() >= 1 << 16) {
                    copy.writeToCopy(buf.toByteArray(), 0, buf.size());
                    buf.reset();
                }
            }
            if (buf.size() > 0) {
                copy.writeToCopy(buf.toByteArray(), 0, buf.size());
            }
            copy.endCopy();
        } catch (IOException | SQLException | RuntimeException e) {
            if (copy.isActive()) {
                copy.cancelCopy();
            }
            throw e;
        }
    }

    private static BufferedReader open(Path file) throws IOException {
        InputStream in = new GZIPInputStream(Files.newInputStream(file), 1 << 16);
        return new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 1 << 16);
    }

    private static void skipToData(BufferedReader in, Path file) throws IOException {
        for (String line = in.readLine(); line != null; line = in.readLine()) {
            if (line.equals(HEADER)) {
                return;
            }
        }
        throw new IllegalStateException(file.getFileName() + ": not a SchoolSync seed file");
    }
}
