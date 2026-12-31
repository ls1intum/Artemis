package de.tum.cit.aet.artemis.buildagent.service;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** One build attempt's optional Docker statistics and publication, with a separate, bounded wait. */
final class BuildDownloadMeasurement {

    private static final Logger log = LoggerFactory.getLogger(BuildDownloadMeasurement.class);

    private static final long TIMEOUT_SECONDS = 5;

    private volatile long startedNanos;

    private volatile long finishedNanos;

    void run(Runnable measureAndPublish) {
        var task = new FutureTask<Void>(measureAndPublish, null);
        startedNanos = System.nanoTime();
        try {
            Thread.ofVirtual().name("build-download-measurement").start(task);
            task.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        catch (ExecutionException | TimeoutException | RuntimeException e) {
            log.debug("Skipping optional build download statistics", e);
        }
        finally {
            task.cancel(true);
            finishedNanos = System.nanoTime();
        }
    }

    /** The timeout monitor can poll during the measurement or after it completed between polls. */
    long elapsedNanos() {
        long start = startedNanos;
        if (start == 0) {
            return 0;
        }
        long finish = finishedNanos;
        return (finish == 0 ? System.nanoTime() : finish) - start;
    }
}
