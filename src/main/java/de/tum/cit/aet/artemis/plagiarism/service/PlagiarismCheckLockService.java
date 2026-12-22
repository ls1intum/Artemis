package de.tum.cit.aet.artemis.plagiarism.service;

import java.time.Duration;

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

    private final DistributedDataProvider distributedDataProvider;

    public PlagiarismCheckLockService(DistributedDataProvider distributedDataProvider) {
        this.distributedDataProvider = distributedDataProvider;
    }

    /**
     * Acquires the course lock without waiting. The Redis provider renews the lock while the owner is alive,
     * including during repository preparation. A stopped core cannot leave a permanent course marker.
     *
     * @param courseId course being checked
     * @return the lock to release in the calling thread's finally block
     * @throws BadRequestAlertException if another check already holds the course
     */
    public DistributedLock claimCourse(long courseId) {
        var lock = distributedDataProvider.getLock("plagiarism-check-course-" + courseId);
        if (!lock.tryLock(Duration.ZERO)) {
            throw new BadRequestAlertException("Only one active plagiarism check per course allowed", "PlagiarismCheck", "oneActivePlagiarismCheck");
        }
        return lock;
    }
}
