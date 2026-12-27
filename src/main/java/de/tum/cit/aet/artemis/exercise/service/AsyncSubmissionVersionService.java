package de.tum.cit.aet.artemis.exercise.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.exercise.repository.SubmissionVersionRepository;

/**
 * Writes submission versions off the request thread.
 * <p>
 * This is a separate bean rather than an {@code @Async} method on {@link SubmissionVersionService} because Spring
 * implements {@code @Async} with a proxy: a call from one method of a bean to another method of the same bean does not
 * pass through that proxy and would silently run synchronously.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class AsyncSubmissionVersionService {

    private static final Logger log = LoggerFactory.getLogger(AsyncSubmissionVersionService.class);

    private final SubmissionVersionRepository submissionVersionRepository;

    public AsyncSubmissionVersionService(SubmissionVersionRepository submissionVersionRepository) {
        this.submissionVersionRepository = submissionVersionRepository;
    }

    /**
     * Persists one submission version.
     * <p>
     * Takes identifiers and an already serialized content string rather than the entities themselves, so nothing loaded
     * by the request's session is touched here. The insert checks both references without loading either graph.
     * <p>
     * A failure is logged rather than propagated. There is no caller left to return it to, and losing a version must
     * not be able to affect the submission it describes, which is already saved by this point.
     *
     * @param submissionId the submission the version belongs to
     * @param authorId     the user who authored the submission update
     * @param content      the serialized submission content
     */
    @Async("submissionVersionExecutor")
    public void write(long submissionId, long authorId, String content) {
        try {
            if (submissionVersionRepository.insertVersion(submissionId, authorId, content, Instant.now()) == 0) {
                log.debug("Skipping version for submission {} because the submission or author no longer exists", submissionId);
            }
        }
        catch (Exception e) {
            log.error("Could not write the submission version for submission {}", submissionId, e);
        }
    }
}
