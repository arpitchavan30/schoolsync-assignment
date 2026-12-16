package com.arpit.schoolsync.seed;

import java.nio.file.Path;
import java.util.List;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Runs the one-shot commands: {@code migrate} (Flyway already ran while the context started) and
 * {@code seed [--term=1|2]}.
 */
@Component
@Profile("cli")
public class CliRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(CliRunner.class);

    private final DataSource dataSource;
    private final String seedDir;

    public CliRunner(DataSource dataSource, @Value("${schoolsync.seed-dir}") String seedDir) {
        this.dataSource = dataSource;
        this.seedDir = seedDir;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        String command = args.getNonOptionArgs().get(0);
        switch (command) {
            case "migrate" -> log.info("Migrations are up to date.");
            case "seed" -> {
                List<String> t = args.getOptionValues("term");
                int term = t == null ? 1 : Integer.parseInt(t.get(0));
                if (term != 1 && term != 2) {
                    throw new IllegalArgumentException("--term must be 1 or 2");
                }
                new SeedLoader(dataSource).load(Path.of(seedDir), term);
            }
            default -> throw new IllegalArgumentException("Unknown command: " + command);
        }
    }
}
