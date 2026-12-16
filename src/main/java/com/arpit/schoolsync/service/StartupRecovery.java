package com.arpit.schoolsync.service;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Resumes interrupted work when the web service starts (not for one-shot commands like migrate and seed). */
@Component
@Profile("!cli")
public class StartupRecovery {

    private final BuildService builds;

    public StartupRecovery(BuildService builds) {
        this.builds = builds;
    }

    @EventListener(ApplicationReadyEvent.class)
    void onReady() {
        builds.recover();
        builds.startJanitor();
    }
}
