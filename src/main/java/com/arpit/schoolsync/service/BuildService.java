package com.arpit.schoolsync.service;

import com.arpit.schoolsync.db.CleanTables;
import com.arpit.schoolsync.db.JobStore;
import com.arpit.schoolsync.db.RawRecords;
import com.arpit.schoolsync.db.VersionStore;
import com.arpit.schoolsync.tenant.TenantContext;
import jakarta.annotation.PreDestroy;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Starts builds and runs them on a small in-process worker pool. The job row in PostgreSQL is the source of
 * truth for progress, so a client polling GET /jobs/{id} sees the same thing from any request.
 *
 * <p>This is deliberately simple. In production the queue would be external (so work survives restarts and can
 * be spread over several worker processes); see docs/adr-001.md.
 */
@Service
public class BuildService {

    private static final Logger log = LoggerFactory.getLogger(BuildService.class);

    private final RawRecords raw;
    private final VersionStore versions;
    private final JobStore jobs;
    private final CleanTables tables;
    private final TransactionTemplate tx;

    // Two workers: builds of different datasets run side by side, the database does the heavy lifting.
    private final ExecutorService pool = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "build-worker");
        t.setDaemon(true);
        return t;
    });
    private final ScheduledExecutorService janitor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "retired-table-janitor");
        t.setDaemon(true);
        return t;
    });

    public BuildService(RawRecords raw, VersionStore versions, JobStore jobs, CleanTables tables,
            TransactionTemplate tx) {
        this.raw = raw;
        this.versions = versions;
        this.jobs = jobs;
        this.tables = tables;
        this.tx = tx;
    }

    /** Queues a build and returns its job id at once (the endpoint answers 202). */
    public UUID start(String dataset, int version) {
        if (!raw.datasetExists(dataset)) {
            throw Failures.datasetNotFound(dataset);
        }
        if (versions.find(dataset, version).isEmpty()) {
            throw Failures.versionNotFound(dataset, version);
        }
        UUID id = jobs.create(dataset, version);
        submit(TenantContext.require(), id, dataset, version);
        return id;
    }

    /** Runs a build to completion in the calling thread. Used by activation, which has to wait for it. */
    public void runNow(UUID jobId, String dataset, int version) {
        run(TenantContext.require(), jobId, dataset, version);
    }

    public UUID createJob(String dataset, int version) {
        return jobs.create(dataset, version);
    }

    private void submit(String tenant, UUID id, String dataset, int version) {
        pool.submit(() -> run(tenant, id, dataset, version));
    }

    private void run(String tenant, UUID id, String dataset, int version) {
        TenantContext.runAs(tenant, () -> {
            try {
                jobs.markRunning(id);
                VersionStore.VersionRow v = versions.find(dataset, version).orElseThrow();
                tx.executeWithoutResult(s -> tables.build(dataset, version, v.columns(), id, jobs));
                tables.dropRetired();
            } catch (Exception e) {
                log.error("Build failed for dataset {} version {}", dataset, version, e);
                jobs.markFailed(id, shortMessage(e));
            }
        });
    }

    /** Called once at startup: re-queue jobs that never started; running ones died with the old process. */
    public void recover() {
        for (JobStore.Job j : jobs.recoverAfterRestart()) {
            log.info("Re-queueing build job {}", j.id());
            submit(j.tenant(), j.id(), j.dataset(), j.version());
        }
    }

    public void startJanitor() {
        janitor.scheduleWithFixedDelay(() -> {
            try {
                tables.dropRetired();
            } catch (Exception e) {
                log.warn("Could not drop retired tables", e);
            }
        }, 60, 60, TimeUnit.SECONDS);
    }

    @PreDestroy
    void shutdown() {
        pool.shutdown();
        janitor.shutdownNow();
    }

    /** First line only, and bounded: enough for a person to act on, never a stack trace. */
    static String shortMessage(Exception e) {
        String m = e.getMessage() == null ? "" : e.getMessage().lines().findFirst().orElse("");
        String text = e.getClass().getSimpleName() + (m.isBlank() ? "" : ": " + m);
        return text.length() > 300 ? text.substring(0, 300) : text;
    }
}
