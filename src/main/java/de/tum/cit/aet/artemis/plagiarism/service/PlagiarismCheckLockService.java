package de.tum.cit.aet.artemis.plagiarism.service;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.lock.DistributedLock;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;

/** Serializes text checks, programming checks and native reports within each course. */
@Conditional(PlagiarismEnabled.class)
@Lazy
@Service
public class PlagiarismCheckLockService {

    private static final Logger log = LoggerFactory.getLogger(PlagiarismCheckLockService.class);

    private final DistributedDataProvider distributedDataProvider;

    public PlagiarismCheckLockService(DistributedDataProvider distributedDataProvider) {
        this.distributedDataProvider = distributedDataProvider;
    }

    /**
     * Acquires the course lock without waiting. The Redis provider renews the lock while the owner is alive,
     * including during repository preparation. A stopped core cannot leave a permanent course marker.
     *
     * @param courseId course being checked
     * @return the lock to pass to {@link #release} in the calling thread's finally block
     * @throws BadRequestAlertException if another check already holds the course
     */
    public DistributedLock claimCourse(long courseId) {
        var lock = distributedDataProvider.getLock("plagiarism-check-course-" + courseId);
        if (!lock.tryLock(Duration.ZERO)) {
            throw new BadRequestAlertException("Only one active plagiarism check per course allowed", "PlagiarismCheck", "oneActivePlagiarismCheck");
        }
        return lock;
    }

    /**
     * Releases the course lock. A lock that expired while its owner could not renew it, for example during a pause of the core or an outage of the store, can no longer be
     * released. The check itself is complete at this point, so the failure must replace neither its result nor its own exception.
     *
     * @param lock     the lock returned by {@link #claimCourse}
     * @param courseId course that was checked
     */
    public void release(DistributedLock lock, long courseId) {
        try {
            lock.unlock();
        }
        catch (RuntimeException ex) {
            log.warn("Could not release the plagiarism check lock of course {}. It expires on its own if this node still owns it.", courseId, ex);
        }
    }
}
