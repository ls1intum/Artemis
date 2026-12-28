package de.tum.cit.aet.artemis.exercise.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;

/**
 * Deletes submissions together with the uploaded file that belongs to them. A submission that can be a file upload must be deleted here and not through its repository, because
 * the database does not know the file.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class SubmissionDeletionService {

    private static final Logger log = LoggerFactory.getLogger(SubmissionDeletionService.class);

    private final SubmissionRepository submissionRepository;

    private final FileService fileService;

    public SubmissionDeletionService(SubmissionRepository submissionRepository, FileService fileService) {
        this.submissionRepository = submissionRepository;
        this.fileService = fileService;
    }

    /**
     * Deletes the submission and then its uploaded file, so that the file is kept if the submission cannot be deleted.
     *
     * @param submission the stored submission
     */
    public void delete(Submission submission) {
        submissionRepository.deleteById(submission.getId());
        if (submission instanceof FileUploadSubmission fileUploadSubmission) {
            deleteUploadedFile(fileUploadSubmission);
        }
    }

    /**
     * A malformed or legacy stored path must not stop the surrounding deletion (e.g. a course or exam reset), which would otherwise leave the course half-reset.
     */
    private void deleteUploadedFile(FileUploadSubmission submission) {
        if (submission.getFilePath() == null) {
            return;
        }
        try {
            submission.fileLocation().ifPresentOrElse(location -> fileService.schedulePathForDeletion(location.path(), 0),
                    () -> log.warn("Could not delete the file of file-upload submission {}: the stored path '{}' names no location and its exercise is not known",
                            submission.getId(), submission.getFilePath()));
        }
        catch (RuntimeException e) {
            log.warn("Could not delete the file of file-upload submission {} (stored path '{}')", submission.getId(), submission.getFilePath(), e);
        }
    }
}
