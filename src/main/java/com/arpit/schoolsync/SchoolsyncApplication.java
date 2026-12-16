package com.arpit.schoolsync;

import java.util.Set;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class SchoolsyncApplication {

    /** Commands that run once and exit instead of starting the web server. */
    static final Set<String> COMMANDS = Set.of("migrate", "seed");

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(SchoolsyncApplication.class);
        if (args.length > 0 && COMMANDS.contains(args[0])) {
            // Flyway runs while the context starts, so "migrate" needs no code of its own.
            app.setWebApplicationType(WebApplicationType.NONE);
            app.setAdditionalProfiles("cli");
            System.exit(SpringApplication.exit(app.run(args)));
        }
        app.run(args);
    }
}
