package de.tum.cit.aet.artemis.fileupload.web;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.repository.GradingCriterionRepository;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.config.openapi.NullableSuccessBody;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EmptyFileException;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastTutorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.HeaderUtil;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseContextDTO;
import de.tum.cit.aet.artemis.exercise.dto.ResultWithFeedbackDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.exercise.service.SubmissionViewService;
import de.tum.cit.aet.artemis.exercise.web.AbstractSubmissionResource;
import de.tum.cit.aet.artemis.fileupload.config.FileUploadEnabled;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.fileupload.dto.FileUploadSubmissionDTO;
import de.tum.cit.aet.artemis.fileupload.dto.FileUploadSubmissionInputDTO;
import de.tum.cit.aet.artemis.fileupload.repository.FileUploadExerciseRepository;
import de.tum.cit.aet.artemis.fileupload.repository.FileUploadSubmissionRepository;
import de.tum.cit.aet.artemis.fileupload.service.FileUploadSubmissionService;
import de.tum.cit.aet.artemis.notification.service.notifications.SingleUserNotificationService;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for managing FileUploadSubmission.
 */
@Conditional(FileUploadEnabled.class)
@Lazy
@FeatureUsage(UserFeature.FILE_UPLOAD_EXERCISES)
@RestController
@RequestMapping("api/fileupload/")
public class FileUploadSubmissionResource extends AbstractSubmissionResource {

    private static final String ENTITY_NAME = "fileUploadSubmission";

    private static final Logger log = LoggerFactory.getLogger(FileUploadSubmissionResource.class);

    /** Any whitespace inside a file pattern, removed before the pattern is split into its endings. */
    private static final Pattern WHITESPACE = Pattern.compile("\\s");

    @Value("${jhipster.clientApp.name}")
    private String applicationName;

    private final FileUploadSubmissionService fileUploadSubmissionService;

    private final FileUploadSubmissionRepository fileUploadSubmissionRepository;

    private final FileUploadExerciseRepository fileUploadExerciseRepository;

    private final GradingCriterionRepository gradingCriterionRepository;

    private final SingleUserNotificationService singleUserNotificationService;

    private final SubmissionViewService submissionViewService;

    public FileUploadSubmissionResource(SubmissionRepository submissionRepository, FileUploadSubmissionService fileUploadSubmissionService,
            FileUploadExerciseRepository fileUploadExerciseRepository, AuthorizationCheckService authCheckService, UserRepository userRepository,
            ExerciseRepository exerciseRepository, GradingCriterionRepository gradingCriterionRepository, StudentParticipationRepository studentParticipationRepository,
            FileUploadSubmissionRepository fileUploadSubmissionRepository, SingleUserNotificationService singleUserNotificationService,
            SubmissionViewService submissionViewService) {
        super(submissionRepository, authCheckService, userRepository, exerciseRepository, fileUploadSubmissionService, studentParticipationRepository);
        this.fileUploadSubmissionService = fileUploadSubmissionService;
        this.fileUploadExerciseRepository = fileUploadExerciseRepository;
        this.gradingCriterionRepository = gradingCriterionRepository;
        this.fileUploadSubmissionRepository = fileUploadSubmissionRepository;
        this.singleUserNotificationService = singleUserNotificationService;
        this.submissionViewService = submissionViewService;
    }

    /**
     * POST exercises/:exerciseId/file-upload-submissions : Create a new fileUploadSubmission
     *
     * @param exerciseId                of the file upload exercise a submission should be created for
     * @param fileUploadSubmissionInput the fileUploadSubmission input DTO to create
     * @param file                      The uploaded file belonging to the submission
     * @return the ResponseEntity with status 200 and with body the new {@link FileUploadSubmissionDTO}, or with status 400 (Bad Request) if the fileUploadSubmission has already an
     *         ID
     */
    @PostMapping(value = "exercises/{exerciseId}/file-upload-submissions", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @EnforceAtLeastStudent
    // Both parts are required, so the body is too; the parts alone leave it optional in the specification.
    @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true)
    public ResponseEntity<FileUploadSubmissionDTO> createFileUploadSubmission(@PathVariable long exerciseId,
            @RequestPart("submission") FileUploadSubmissionInputDTO fileUploadSubmissionInput, @RequestPart("file") MultipartFile file) {
        log.debug("REST request to submit new file upload submission : {}", fileUploadSubmissionInput);
        return handleFileUploadSubmission(exerciseId, fileUploadSubmissionInput, file);
    }

    @NonNull
    private ResponseEntity<FileUploadSubmissionDTO> handleFileUploadSubmission(long exerciseId, FileUploadSubmissionInputDTO fileUploadSubmissionInput, MultipartFile file) {
        long start = System.currentTimeMillis();
        checkFileLength(file);
        // Course roles are loaded with the user so the course-membership checks on this path (the submission
        // allowance check and the detail filtering) resolve in memory instead of each issuing its own query. This
        // is the autosave path, so it runs repeatedly per student per exercise.
        final var user = userRepository.getUserWithCourseRolesAndAuthorities();
        final var exercise = fileUploadExerciseRepository.findByIdElseThrow(exerciseId);
        FileUploadSubmission fileUploadSubmission = fileUploadSubmissionInput.toEntity();

        checkFilePattern(file, exercise);

        if (fileUploadSubmissionInput.exerciseId() != null && fileUploadSubmissionInput.exerciseId() != exerciseId) {
            throw new BadRequestAlertException("ExerciseId in Body doesn't match ExerciseId in path!", "exerciseId", "400");
        }
        // Check ownership before validating the exercise relation to avoid exposing arbitrary submission/exercise pairs.
        fileUploadSubmissionService.checkSubmissionAllowanceElseThrow(exercise, fileUploadSubmission, user);
        validateSubmissionIdBelongsToExercise(fileUploadSubmissionInput.id(), exerciseId);

        final FileUploadSubmission submission;
        try {
            submission = fileUploadSubmissionService.handleFileUploadSubmission(fileUploadSubmission, file, exercise, user);
        }
        catch (IOException e) {
            throw new BadRequestAlertException("The uploaded file could not be saved on the server", ENTITY_NAME, "cantSaveFile");
        }
        catch (EmptyFileException e) {
            throw new BadRequestAlertException("The uploaded file is empty", ENTITY_NAME, "cantSaveFile");
        }

        boolean isOwner = authCheckService.isOwnerOfParticipation((StudentParticipation) submission.getParticipation(), user);
        fileUploadSubmissionService.hideDetails(submission, user);
        long end = System.currentTimeMillis();
        log.info("handleFileUploadSubmission took {}ms for exercise {} and user {}", end - start, exerciseId, user.getLogin());
        return ResponseEntity.ok(FileUploadSubmissionDTO.ofAfterSubmit(submission, isOwner));
    }

    private void validateSubmissionIdBelongsToExercise(Long submissionId, long exerciseId) {
        if (submissionId == null) {
            return;
        }
        if (fileUploadSubmissionRepository.findWithTeamStudentsAndParticipationAndExerciseByIdAndExerciseId(submissionId, exerciseId).isEmpty()) {
            throw new BadRequestAlertException("SubmissionId does not belong to ExerciseId in path!", ENTITY_NAME, "submissionExerciseMismatch");
        }
    }

    private FileUploadExerciseAccessRights getAccessRights(FileUploadExercise exercise, User user) {
        return new FileUploadExerciseAccessRights(authCheckService.isAtLeastTeachingAssistantForExercise(exercise, user),
                authCheckService.isAtLeastEditorForExercise(exercise, user), authCheckService.isAtLeastInstructorForExercise(exercise, user));
    }

    private record FileUploadExerciseAccessRights(boolean isAtLeastTutor, boolean isAtLeastEditor, boolean isAtLeastInstructor) {
    }

    private static void checkFilePattern(MultipartFile file, FileUploadExercise exercise) {
        // Check the pattern
        final String[] splittedFileName = file.getOriginalFilename().split("\\.");
        final String fileSuffix = splittedFileName[splittedFileName.length - 1].toLowerCase(Locale.ROOT);
        // The pattern is a comma separated list of plain file endings, so the check is a membership test. Joining
        // them into an alternation and matching against that would let a metacharacter in instructor input decide what
        // the expression means. Set.copyOf rather than Set.of, because the exercise validation accepts a pattern that
        // names the same ending twice and Set.of rejects duplicates.
        Set<String> allowedFileEndings = Set.copyOf(Arrays.asList(WHITESPACE.matcher(exercise.getFilePattern().toLowerCase(Locale.ROOT)).replaceAll("").split(",")));
        if (!allowedFileEndings.contains(fileSuffix)) {
            throw new BadRequestAlertException("The uploaded file has the wrong type!", ENTITY_NAME, "fileUploadSubmissionIllegalFileType");
        }
    }

    /**
     * GET file-upload-submissions/:submissionId : get the submission with a specific assessment, which only instructors may select.
     *
     * @param submissionId of the fileUploadSubmission to retrieve
     * @param resultId     of the assessment
     * @return the ResponseEntity with status 200 (OK) and with body the {@link FileUploadSubmissionDTO}, or with status 404 (Not Found)
     */
    @FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
    @GetMapping("file-upload-submissions/{submissionId}")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<FileUploadSubmissionDTO> getFileUploadSubmission(@PathVariable Long submissionId, @RequestParam Long resultId) {
        log.debug("REST request to get FileUploadSubmission with id: {}", submissionId);
        User user = userRepository.getUserWithAuthorities();
        var fileUploadExercise = findExerciseToAssessElseThrow(submissionId, user, resultId);

        var fileUploadSubmission = (FileUploadSubmission) submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(submissionId);
        if (fileUploadSubmission.getManualResultsById(resultId) == null) {
            return ResponseEntity.badRequest()
                    .headers(HeaderUtil.createFailureAlert(applicationName, true, "FileUploadSubmission", "ResultNotFound", "No Result was found for the given ID.")).body(null);
        }
        return assessmentResponse(fileUploadSubmission, fileUploadExercise, user);
    }

    /**
     * POST file-upload-submissions/:submissionId/lock : open the submission for assessment and lock it for the current user, unless another assessor already works on it.
     *
     * @param submissionId    of the fileUploadSubmission to assess
     * @param correctionRound of the assessment
     * @return the ResponseEntity with status 200 (OK) and with body the {@link FileUploadSubmissionDTO}, or with status 404 (Not Found)
     */
    @FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
    @PostMapping("file-upload-submissions/{submissionId}/lock")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<FileUploadSubmissionDTO> lockFileUploadSubmission(@PathVariable Long submissionId,
            @RequestParam(value = "correction-round", defaultValue = "0") int correctionRound) {
        log.debug("REST request to lock FileUploadSubmission with id: {}", submissionId);
        User user = userRepository.getUserWithAuthorities();
        var fileUploadExercise = findExerciseToAssessElseThrow(submissionId, user, null);
        fileUploadSubmissionService.checkCorrectionRoundIsValidElseThrow(fileUploadExercise, submissionId, correctionRound);

        var fileUploadSubmission = fileUploadSubmissionService.lockAndGetFileUploadSubmission(submissionId, fileUploadExercise, correctionRound);
        fileUploadSubmission.removeNotNeededResults(correctionRound);
        return assessmentResponse(fileUploadSubmission, fileUploadExercise, user);
    }

    private FileUploadExercise findExerciseToAssessElseThrow(long submissionId, User user, @Nullable Long resultId) {
        var studentParticipation = (StudentParticipation) fileUploadSubmissionRepository.findByIdElseThrow(submissionId).getParticipation();
        var fileUploadExercise = (FileUploadExercise) studentParticipation.getExercise();
        authCheckService.checkIsAllowedToAssessExerciseElseThrow(fileUploadExercise, user, resultId);
        fileUploadSubmissionService.checkThatAssessmentIsPossibleElseThrow(fileUploadExercise, studentParticipation);
        return fileUploadExercise;
    }

    private ResponseEntity<FileUploadSubmissionDTO> assessmentResponse(FileUploadSubmission submission, FileUploadExercise exercise, User user) {
        submission.getParticipation().getExercise().setGradingCriteria(gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(exercise.getId()));
        fileUploadSubmissionService.hideDetails(submission, user);
        var accessRights = getAccessRights(exercise, user);
        return ResponseEntity
                .ok(FileUploadSubmissionDTO.ofForAssessment(submission, accessRights.isAtLeastTutor(), accessRights.isAtLeastEditor(), accessRights.isAtLeastInstructor()));
    }

    /**
     * Lists submissions with participant identities for instructors, optionally restricted to their own assessments.
     *
     * @param exerciseId      the exercise to list submissions for
     * @param submittedOnly   whether to return only submitted submissions (ignored for the self selection)
     * @param assessedByMe    whether to return only the current instructor's assessments
     * @param correctionRound the correction round for the self selection
     * @return the identified submissions
     */
    @FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
    @GetMapping("exercises/{exerciseId}/file-upload-submissions")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<List<FileUploadSubmissionDTO>> getAllFileUploadSubmissions(@PathVariable Long exerciseId, @RequestParam(defaultValue = "false") boolean submittedOnly,
            @RequestParam(defaultValue = "false") boolean assessedByMe, @RequestParam(value = "correction-round", defaultValue = "0") int correctionRound) {
        return ResponseEntity.ok(getSubmissionList(exerciseId, submittedOnly, assessedByMe, correctionRound, true));
    }

    /**
     * Lists only the authenticated user's assessments with anonymous participants, including for instructor callers.
     *
     * @param exerciseId      the exercise to list assessments for
     * @param correctionRound the correction round to select
     * @return the anonymous assessed submissions
     */
    @FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
    @GetMapping("exercises/{exerciseId}/file-upload-submissions/assessed-by-me")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<List<FileUploadSubmissionDTO>> getMyAssessedFileUploadSubmissions(@PathVariable Long exerciseId,
            @RequestParam(value = "correction-round", defaultValue = "0") int correctionRound) {
        return ResponseEntity.ok(getSubmissionList(exerciseId, false, true, correctionRound, false));
    }

    private List<FileUploadSubmissionDTO> getSubmissionList(Long exerciseId, boolean submittedOnly, boolean assessedByMe, int correctionRound, boolean includeParticipant) {
        return getSubmissionsForList(exerciseId, submittedOnly, assessedByMe, correctionRound).stream()
                .map(submission -> FileUploadSubmissionDTO.ofForList(submission, includeParticipant)).toList();
    }

    /**
     * GET exercises/:exerciseId/file-upload-submission-without-assessment : get one File Upload Submission without assessment.
     *
     * @param exerciseId      of the exercise
     * @param correctionRound for which we want to find the submission
     * @return the ResponseEntity with status 200 (OK) and the {@link FileUploadSubmissionDTO} in body, which is empty when no submission is eligible for assessment
     */
    @FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
    @GetMapping("exercises/{exerciseId}/file-upload-submission-without-assessment")
    @EnforceAtLeastTutorInExercise
    @NullableSuccessBody
    @ApiResponse(responseCode = "200", description = "The submission, or an empty body if none is eligible for assessment")
    public ResponseEntity<FileUploadSubmissionDTO> getFileUploadSubmissionWithoutAssessment(@PathVariable Long exerciseId,
            @RequestParam(value = "correction-round", defaultValue = "0") int correctionRound) {
        log.debug("REST request to get a file upload submission without assessment");
        final FileUploadExercise fileUploadExercise = findExerciseWithNextSubmissionElseThrow(exerciseId, correctionRound);
        return fileUploadSubmissionService.getRandomFileUploadSubmissionEligibleForNewAssessment(fileUploadExercise, fileUploadExercise.isExamExercise(), correctionRound)
                .map(submission -> nextSubmissionResponse(submission, fileUploadExercise)).orElseGet(() -> ResponseEntity.ok(null));
    }

    /**
     * POST exercises/:exerciseId/file-upload-submission-without-assessment/lock : select one File Upload Submission without assessment and lock it for the current user.
     *
     * @param exerciseId      of the exercise
     * @param correctionRound for which we want to find the submission
     * @return the ResponseEntity with status 200 (OK) and the {@link FileUploadSubmissionDTO} in body, or with status 404 (Not Found) if no submission is eligible for assessment
     */
    @FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
    @PostMapping("exercises/{exerciseId}/file-upload-submission-without-assessment/lock")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<FileUploadSubmissionDTO> lockFileUploadSubmissionWithoutAssessment(@PathVariable Long exerciseId,
            @RequestParam(value = "correction-round", defaultValue = "0") int correctionRound) {
        log.debug("REST request to lock a file upload submission without assessment");
        final FileUploadExercise fileUploadExercise = findExerciseWithNextSubmissionElseThrow(exerciseId, correctionRound);
        var submission = fileUploadSubmissionService.lockAndGetFileUploadSubmissionWithoutResult(fileUploadExercise, fileUploadExercise.isExamExercise(), correctionRound);
        return nextSubmissionResponse(submission, fileUploadExercise);
    }

    private FileUploadExercise findExerciseWithNextSubmissionElseThrow(long exerciseId, int correctionRound) {
        if (!(exerciseRepository.findByIdElseThrow(exerciseId) instanceof FileUploadExercise fileUploadExercise)) {
            throw new BadRequestAlertException("The requested exercise was not found.", "exerciseId", "400");
        }
        // Check if tutors can start assessing the students submission
        fileUploadSubmissionService.checkIfExerciseDueDateIsReached(fileUploadExercise);
        fileUploadSubmissionService.checkCorrectionRoundIsValidElseThrow(fileUploadExercise, correctionRound);

        // Check if the limit of simultaneously locked submissions has been reached
        fileUploadSubmissionService.checkSubmissionLockLimit(fileUploadExercise.getCourseViaExerciseGroupOrCourseMember().getId());
        return fileUploadExercise;
    }

    private ResponseEntity<FileUploadSubmissionDTO> nextSubmissionResponse(FileUploadSubmission submission, FileUploadExercise fileUploadExercise) {
        // Make sure the exercise is connected to the participation in the json response
        submission.getParticipation().setExercise(fileUploadExercise);
        // Load the course roles only when a submission needs filtering and access-right flags in its response.
        return assessmentResponse(submission, fileUploadExercise, userRepository.getUserWithCourseRolesAndAuthorities());
    }

    /**
     * GET participations/:participationId/file-upload-editor : Returns the data needed for the file upload editor, which includes the participation, fileUploadSubmission with
     * answer if existing and the assessments if the submission was already submitted.
     *
     * @param participationId for which to find the data for the file upload editor
     * @return the ResponseEntity with the {@link FileUploadSubmissionDTO} as body
     */
    @GetMapping("participations/{participationId}/file-upload-editor")
    @EnforceAtLeastStudent
    public ResponseEntity<FileUploadSubmissionDTO> getDataForFileUpload(@PathVariable Long participationId) {
        return getDataForFileUpload(participationId, false);
    }

    /**
     * Returns the file upload editor data for staff in the owning exercise.
     *
     * @param participationId the participation to view
     * @return the staff editor data and capabilities
     */
    @GetMapping("participations/{participationId}/file-upload-editor/for-staff")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<FileUploadSubmissionDTO> getDataForFileUploadForStaff(@PathVariable Long participationId) {
        return getDataForFileUpload(participationId, true);
    }

    private ResponseEntity<FileUploadSubmissionDTO> getDataForFileUpload(Long participationId, boolean staffView) {
        var context = submissionViewService.findContextElseThrow(participationId, staffView);
        ExerciseContextDTO exercise = context.exercise();
        if (exercise.exerciseType() != ExerciseType.FILE_UPLOAD) {
            return ResponseEntity.badRequest().headers(HeaderUtil.createFailureAlert(applicationName, true, "fileUploadExercise", "wrongExerciseType",
                    "The exercise of the participation is not a file upload exercise.")).body(null);
        }

        boolean isOwner = context.isOwnedBy(SecurityUtils.getCurrentUserLogin().orElseThrow());
        if (!staffView) {
            if (!isOwner) {
                throw new AccessForbiddenException("participation", participationId);
            }
            if (exercise.isExamExercise()) {
                fileUploadSubmissionService.checkExamContentReleasedToOwnerElseThrow(context);
            }
        }

        // make sure only the latest submission is sent to the client
        var submission = submissionRepository.findRowsByParticipationId(participationId).stream()
                .max((a, b) -> Submission.compareSubmissionDates(a.submissionDate(), a.id(), b.submissionDate(), b.id()))
                .map(latest -> submissionViewService.withResults(List.of(latest)).getFirst())
                .map(latest -> latest.withResults(selectEditorResults(latest.results(), exercise, staffView))).orElse(null);

        boolean isAtLeastTutor = authCheckService.isAtLeastTeachingAssistantInExercise(exercise.id());
        boolean isAtLeastEditor = authCheckService.isAtLeastEditorInExercise(exercise.id());
        boolean isAtLeastInstructor = authCheckService.isAtLeastInstructorInExercise(exercise.id());
        // Tutors must not see the student behind a submission of somebody else (double-blind); instructors and the owner may.
        boolean includeParticipant = isOwner || isAtLeastInstructor;
        return ResponseEntity.ok(FileUploadSubmissionDTO.ofForEditor(submission, context.withExercise(exercise.withoutSensitiveInformation()), isOwner, isAtLeastTutor,
                isAtLeastEditor, isAtLeastInstructor, includeParticipant));
    }

    /**
     * Selects the results that the file upload editor shows: none while the latest one is unfinished or the assessment due date is not over. The owner gets no internal details
     * of any of them. Staff see the assessor of the latest one.
     */
    private static List<ResultWithFeedbackDTO> selectEditorResults(List<ResultWithFeedbackDTO> results, ExerciseContextDTO exercise, boolean staffView) {
        if (results.isEmpty() || !results.getLast().result().isAssessed() || !ExerciseDateService.isAfterAssessmentDueDate(exercise)) {
            return List.of();
        }
        if (!staffView) {
            return results.stream().map(ResultWithFeedbackDTO::withoutSensitiveInformation).toList();
        }
        ResultWithFeedbackDTO latestResult = results.getLast();
        return results.stream().map(result -> result == latestResult ? result : result.withoutAssessor()).toList();
    }

    /**
     * Throws IllegalArgumentException if the file length is over MAX_SUBMISSION_FILE_SIZE.
     *
     * @param file the file in the file upload submission
     */
    private void checkFileLength(MultipartFile file) {
        // Check the file size
        if (file.getSize() > Constants.MAX_SUBMISSION_FILE_SIZE) {
            // NOTE: Maximum file size for submission is MAX_SUBMISSION_FILE_SIZE
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "The maximum file size is " + Constants.MAX_SUBMISSION_FILE_SIZE + " MB!");
        }
    }
}
