package de.tum.cit.aet.artemis.fileupload.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;
import de.tum.cit.aet.artemis.assessment.repository.FeedbackRepository;
import de.tum.cit.aet.artemis.assessment.repository.ManualResultCreationRepository;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.service.FeedbackService;
import de.tum.cit.aet.artemis.athena.api.AthenaApi;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.EmptyFileException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.file.FileUploadService;
import de.tum.cit.aet.artemis.core.util.FileSystemLocation;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.api.ExamAccessApi;
import de.tum.cit.aet.artemis.exam.api.ExamSubmissionApi;
import de.tum.cit.aet.artemis.exam.config.ExamApiNotPresentException;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.repository.ParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.exercise.service.ParticipationService;
import de.tum.cit.aet.artemis.exercise.service.SubmissionService;
import de.tum.cit.aet.artemis.exercise.service.team.TeamAssessmentService;
import de.tum.cit.aet.artemis.fileupload.config.FileUploadEnabled;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.fileupload.repository.FileUploadSubmissionRepository;

@Conditional(FileUploadEnabled.class)
@Lazy
@Service
public class FileUploadSubmissionService extends SubmissionService {

    private static final Logger log = LoggerFactory.getLogger(FileUploadSubmissionService.class);

    private final FileUploadSubmissionRepository fileUploadSubmissionRepository;

    private final FileUploadService fileUploadService;

    private final ExerciseDateService exerciseDateService;

    private final DistributedDataProvider distributedDataProvider;

    private final Optional<ExamSubmissionApi> examSubmissionApi;

    private final Optional<ExamAccessApi> examAccessApi;

    public FileUploadSubmissionService(FileUploadSubmissionRepository fileUploadSubmissionRepository, SubmissionRepository submissionRepository, ResultRepository resultRepository,
            ParticipationService participationService, UserRepository userRepository, StudentParticipationRepository studentParticipationRepository,
            FileUploadService fileUploadService, AuthorizationCheckService authCheckService, FeedbackRepository feedbackRepository, ExerciseDateService exerciseDateService,
            ParticipationRepository participationRepository, ComplaintRepository complaintRepository, FeedbackService feedbackService, Optional<AthenaApi> athenaApi,
            ManualResultCreationRepository manualResultCreationRepository, DistributedDataProvider distributedDataProvider, Optional<ExamSubmissionApi> examSubmissionApi,
            TeamAssessmentService teamAssessmentService, Optional<ExamAccessApi> examAccessApi) {
        super(submissionRepository, userRepository, authCheckService, resultRepository, studentParticipationRepository, participationService, feedbackRepository,
                exerciseDateService, participationRepository, complaintRepository, feedbackService, athenaApi, manualResultCreationRepository, teamAssessmentService);
        this.fileUploadSubmissionRepository = fileUploadSubmissionRepository;
        this.fileUploadService = fileUploadService;
        this.exerciseDateService = exerciseDateService;
        this.distributedDataProvider = distributedDataProvider;
        this.examSubmissionApi = examSubmissionApi;
        this.examAccessApi = examAccessApi;
    }

    /**
     * Checks that the content of an exam exercise is already available to the owner of a participation.
     *
     * @param exercise      the exam exercise
     * @param participation the participation of the owner
     */
    public void checkExamContentReleasedToOwnerElseThrow(FileUploadExercise exercise, StudentParticipation participation) {
        examAccessApi.orElseThrow(() -> new ExamApiNotPresentException(ExamAccessApi.class)).checkExamContentReleasedToOwnerElseThrow(exercise, participation);
    }

    /**
     * Handles file upload submissions sent from the client and saves them in the database.
     *
     * @param fileUploadSubmission the file upload submission that should be saved
     * @param exercise             the corresponding file upload exercise
     * @param file                 the file that will be stored on the server
     * @param user                 the user who initiated the save/submission
     * @return the saved file upload submission
     * @throws IOException        if file can't be saved
     * @throws EmptyFileException if file is empty
     */
    public FileUploadSubmission handleFileUploadSubmission(FileUploadSubmission fileUploadSubmission, MultipartFile file, FileUploadExercise exercise, User user)
            throws IOException, EmptyFileException {
        var owner = participationService.findSubmitParticipant(exercise, user);
        if (owner == null) {
            throw new ResponseStatusException(HttpStatus.FAILED_DEPENDENCY, "No participant found for " + user.getLogin() + " in exercise " + exercise.getId());
        }
        // All members of a team use the same lock. Read the current submission after acquiring it, since another upload might have replaced its file while we waited.
        var lock = distributedDataProvider.getLock("file-upload-submission:" + exercise.getId() + ":" + owner.getId());
        if (!lock.tryLock(Duration.ofSeconds(10))) {
            throw new ServiceUnavailableException("Another file upload is in progress. Please retry the submission.");
        }
        try {
            if (exercise.isExamExercise()) {
                var api = examSubmissionApi.orElseThrow(() -> new ExamApiNotPresentException(ExamSubmissionApi.class));
                // The exam may have ended or been handed in while the upload waited for the preceding write.
                api.checkSubmissionAllowanceElseThrow(exercise, user);
                api.preventMultipleSubmissions(exercise, fileUploadSubmission, user);
            }
            var participation = participationService.findOneByExerciseAndStudentWithEagerSubmissionsAnyState(exercise, user).orElseThrow(
                    () -> new ResponseStatusException(HttpStatus.FAILED_DEPENDENCY, "No participation found for " + user.getLogin() + " in exercise " + exercise.getId()));
            var resolvedOwner = participation.getParticipant();
            if (resolvedOwner == null || !owner.getId().equals(resolvedOwner.getId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The participation changed. Please retry the submission.");
            }
            return save(fileUploadSubmission, file, participation, exercise);
        }
        finally {
            lock.unlock();
        }
    }

    /**
     * Given an exercise id, find a random file upload submission for that exercise which still doesn't have any manual result.
     * No manual result means that no user has started an assessment for the corresponding submission yet.
     * For exam exercises we should also remove the test run participations as these should not be graded by the tutors.
     *
     * @param fileUploadExercise the exercise for which we want to retrieve a submission without manual result
     * @param correctionRound    - the correction round we want our submission to have results for
     * @param examMode           flag to determine if test runs should be ignored. This should be set to true for exam exercises
     * @return a fileUploadSubmission without any manual result or an empty Optional if no submission without manual result could be found
     */
    public Optional<FileUploadSubmission> getRandomFileUploadSubmissionEligibleForNewAssessment(FileUploadExercise fileUploadExercise, boolean examMode, int correctionRound) {
        var submissionWithoutResult = super.getRandomAssessableSubmission(fileUploadExercise, examMode, correctionRound);
        if (submissionWithoutResult.isPresent()) {
            FileUploadSubmission fileUploadSubmission = (FileUploadSubmission) submissionWithoutResult.get();
            return Optional.of(fileUploadSubmission);
        }
        return Optional.empty();
    }

    /**
     * Saves a new or updated file upload submission and retires the previous file after the submission has been saved.
     *
     * @param fileUploadSubmission the submission that should be saved
     * @param file                 the file that will be saved on the server
     * @param participation        the participation the submission belongs to
     * @param exercise             the exercise the submission belongs to
     * @return the fileUploadSubmission entity that was saved to the database
     * @throws IOException        if file can't be saved
     * @throws EmptyFileException if file is empty
     */
    private FileUploadSubmission save(FileUploadSubmission fileUploadSubmission, MultipartFile file, StudentParticipation participation, FileUploadExercise exercise)
            throws IOException, EmptyFileException {

        final var dueDate = ExerciseDateService.getDueDate(participation);
        // Important: for exam exercises, we should NOT check the exercise due date, we only check if for course exercises
        if (dueDate.isPresent() && exerciseDateService.isAfterDueDate(participation) && participation.getInitializationDate().isBefore(dueDate.get())) {
            throw new AccessForbiddenException();
        }
        // NOTE: from now on we always set submitted to true to prevent problems here! Except for late submissions of course exercises to prevent issues in auto-save
        if (exercise.isExamExercise() || exerciseDateService.isBeforeDueDate(participation)) {
            fileUploadSubmission.setSubmitted(true);
        }

        if (file.isEmpty()) {
            throw new EmptyFileException(file.getOriginalFilename());
        }
        Long submissionId = fileUploadSubmission.getId();
        Optional<FileUploadSubmission> previousSubmission;
        String newFilePath;
        if (submissionId == null) {
            previousSubmission = participation.findLatestSubmission();
            // The submission id is part of both the directory on disk and the public path.
            fileUploadSubmission.setParticipation(participation);
            fileUploadSubmission = fileUploadSubmissionRepository.save(fileUploadSubmission);
            newFilePath = storeFileForNewSubmission(file, exercise.getId(), fileUploadSubmission.getId());
        }
        else {
            var existingSubmission = participation.getSubmissions().stream().filter(submission -> submissionId.equals(submission.getId())).map(FileUploadSubmission.class::cast)
                    .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "The submission no longer belongs to this participation."));
            previousSubmission = Optional.of(existingSubmission);
            newFilePath = fileUploadService.saveSubmissionFile(file, exercise.getId(), submissionId, existingSubmission.getFilePath() != null);
        }

        // update submission properties
        fileUploadSubmission.setSubmissionDate(ZonedDateTime.now());
        fileUploadSubmission.setType(SubmissionType.MANUAL);
        participation.addSubmission(fileUploadSubmission);

        if (participation.getInitializationState() != InitializationState.FINISHED) {
            participation.setInitializationState(InitializationState.FINISHED);
            // The participation was loaded from the database, so its row exists and only this one column changed. Saving
            // the detached entity would merge it, reading the row back before writing it.
            studentParticipationRepository.updateInitializationState(participation.getId(), InitializationState.FINISHED);
        }

        // remove result from submission (in the unlikely case it is passed here), so that students cannot inject a result
        fileUploadSubmission.setResults(new HashSet<>());

        fileUploadSubmission.setFilePath(newFilePath);
        fileUploadSubmission = fileUploadSubmissionRepository.save(fileUploadSubmission);
        // The previous submission came from the participation, so its stored value still names the file being replaced.
        var newLocation = new FileSystemLocation.FileUploadSubmission(exercise.getId(), fileUploadSubmission.getId(), newFilePath);
        previousSubmission.filter(previous -> previous.getFilePath() != null && !newFilePath.equals(previous.getFilePath()))
                .ifPresent(previous -> deleteReplacedFile(previous, newLocation.path()));
        return fileUploadSubmission;
    }

    /**
     * Removes a superseded file before the upload returns. A subsequent upload can immediately reuse the old filename. The new file is stored at this point, so a file that
     * cannot be removed does not fail the upload.
     *
     * @param previous    the submission as it was before the upload
     * @param replacement the file just published, which may also be named by a legacy stored path
     */
    private static void deleteReplacedFile(FileUploadSubmission previous, Path replacement) {
        try {
            Optional<Path> replaced = previous.fileLocation().map(FileSystemLocation::path);
            if (replaced.isEmpty()) {
                log.warn("Could not delete the replaced file of file-upload submission {}: the stored path '{}' names no location and its exercise is not known", previous.getId(),
                        previous.getFilePath());
            }
            else if (Files.exists(replaced.get()) && !Files.isSameFile(replaced.get(), replacement)) {
                Files.deleteIfExists(replaced.get());
            }
        }
        catch (IOException | RuntimeException e) {
            log.warn("Could not delete the replaced file of file-upload submission {} (stored path '{}')", previous.getId(), previous.getFilePath(), e);
        }
    }

    private String storeFileForNewSubmission(MultipartFile file, long exerciseId, long submissionId) throws IOException {
        try {
            return fileUploadService.saveSubmissionFile(file, exerciseId, submissionId, false);
        }
        catch (IOException | RuntimeException failure) {
            // The student got no answer with the id of the reserved row, so nobody could store a file for it later.
            try {
                fileUploadSubmissionRepository.deleteById(submissionId);
            }
            catch (RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    /**
     * Get the file upload submission with the given ID from the database and lock the submission to prevent other tutors from receiving and assessing it. Additionally, check if
     * the
     * submission lock limit has been reached.
     *
     * @param submissionId       the id of the file upload submission
     * @param fileUploadExercise the corresponding exercise
     * @param correctionRound    the correctionRound for which the submission should lock a result
     * @return the locked file upload submission
     */
    public FileUploadSubmission lockAndGetFileUploadSubmission(Long submissionId, FileUploadExercise fileUploadExercise, int correctionRound) {
        FileUploadSubmission fileUploadSubmission = fileUploadSubmissionRepository
                .findByIdWithEagerResultAndFeedbackAndAssessorAndAssessmentNoteAndParticipationResultsElseThrow(submissionId);

        Result latestResult = fileUploadSubmission.getLatestResult();
        if (latestResult == null || latestResult.getAssessor() == null) {
            Course course = fileUploadExercise.getCourseViaExerciseGroupOrCourseMember();
            if (course == null) {
                throw new IllegalStateException("The course of exercise " + fileUploadExercise.getId() + " cannot be resolved");
            }
            checkSubmissionLockLimit(course.getId());
        }

        // correctionRound always defaults to 0, as fileUpload exercises currently are not supported within exams
        lockSubmission(fileUploadSubmission, correctionRound);
        return fileUploadSubmission;
    }

    /**
     * Get a file upload submission of the given exercise that still needs to be assessed and lock the submission to prevent other tutors from receiving and assessing it.
     *
     * @param fileUploadExercise          the exercise the submission should belong to
     * @param correctionRound             - the correction round we want our submission to have results for
     * @param ignoreTestRunParticipations flag to determine if test runs should be removed. This should be set to true for exam exercises
     * @return a locked file upload submission that needs an assessment
     */
    public FileUploadSubmission lockAndGetFileUploadSubmissionWithoutResult(FileUploadExercise fileUploadExercise, boolean ignoreTestRunParticipations, int correctionRound) {
        var submission = getRandomFileUploadSubmissionEligibleForNewAssessment(fileUploadExercise, ignoreTestRunParticipations, correctionRound)
                .orElseThrow(() -> new EntityNotFoundException("File upload submission for exercise " + fileUploadExercise.getId() + " could not be found"));
        // NOTE: we load the feedback for the submission eagerly to avoid org.hibernate.LazyInitializationException
        submission = fileUploadSubmissionRepository.findByIdWithEagerResultAndFeedbackAndAssessorAndAssessmentNoteAndParticipationResultsElseThrow(submission.getId());
        lockSubmission(submission, correctionRound);
        return submission;
    }
}
