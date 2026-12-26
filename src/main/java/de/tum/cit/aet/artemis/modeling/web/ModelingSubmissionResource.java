package de.tum.cit.aet.artemis.modeling.web;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import jakarta.validation.Valid;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.repository.GradingCriterionRepository;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastTutorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.HeaderUtil;
import de.tum.cit.aet.artemis.course.repository.CourseAthenaConfigRepository;
import de.tum.cit.aet.artemis.exam.api.ExamAccessApi;
import de.tum.cit.aet.artemis.exam.api.ExamSubmissionApi;
import de.tum.cit.aet.artemis.exam.config.ExamApiNotPresentException;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.StudentParticipationSubmitTargetDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.exercise.web.AbstractSubmissionResource;
import de.tum.cit.aet.artemis.modeling.config.ModelingEnabled;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.modeling.dto.ModelingSubmissionRequestDTO;
import de.tum.cit.aet.artemis.modeling.dto.ModelingSubmissionResponseDTO;
import de.tum.cit.aet.artemis.modeling.repository.ModelingExerciseRepository;
import de.tum.cit.aet.artemis.modeling.repository.ModelingSubmissionRepository;
import de.tum.cit.aet.artemis.modeling.service.ModelingSubmissionService;

/**
 * REST controller for managing ModelingSubmission.
 */
@Conditional(ModelingEnabled.class)
@Lazy
@FeatureUsage(UserFeature.MODELING_EXERCISES)
@RestController
@RequestMapping("api/modeling/")
public class ModelingSubmissionResource extends AbstractSubmissionResource {

    private static final Logger log = LoggerFactory.getLogger(ModelingSubmissionResource.class);

    private static final String ENTITY_NAME = "modelingSubmission";

    @Value("${jhipster.clientApp.name}")
    private String applicationName;

    private final ModelingSubmissionService modelingSubmissionService;

    private final ModelingSubmissionRepository modelingSubmissionRepository;

    private final ModelingExerciseRepository modelingExerciseRepository;

    private final GradingCriterionRepository gradingCriterionRepository;

    private final Optional<ExamAccessApi> examAccessApi;

    private final Optional<ExamSubmissionApi> examSubmissionApi;

    private final CourseAthenaConfigRepository courseAthenaConfigRepository;

    public ModelingSubmissionResource(SubmissionRepository submissionRepository, ModelingSubmissionService modelingSubmissionService,
            ModelingExerciseRepository modelingExerciseRepository, AuthorizationCheckService authCheckService, UserRepository userRepository, ExerciseRepository exerciseRepository,
            GradingCriterionRepository gradingCriterionRepository, Optional<ExamSubmissionApi> examSubmissionApi, StudentParticipationRepository studentParticipationRepository,
            ModelingSubmissionRepository modelingSubmissionRepository, Optional<ExamAccessApi> examAccessApi, CourseAthenaConfigRepository courseAthenaConfigRepository) {
        super(submissionRepository, authCheckService, userRepository, exerciseRepository, modelingSubmissionService, studentParticipationRepository);
        this.courseAthenaConfigRepository = courseAthenaConfigRepository;
        this.modelingSubmissionService = modelingSubmissionService;
        this.modelingExerciseRepository = modelingExerciseRepository;
        this.gradingCriterionRepository = gradingCriterionRepository;
        this.examSubmissionApi = examSubmissionApi;
        this.modelingSubmissionRepository = modelingSubmissionRepository;
        this.examAccessApi = examAccessApi;
    }

    /**
     * POST /exercises/{exerciseId}/modeling-submissions : Create a new modeling submission. This is called when a student saves their model the first time after
     * starting the exercise or starting a retry.
     *
     * @param exerciseId         the id of the exercise for which to init a participation
     * @param modelingSubmission the modelingSubmission to create
     * @return the ResponseEntity with status 200 (OK) and the Result as its body, or with status 4xx if the request is invalid
     */
    @PostMapping("exercises/{exerciseId}/modeling-submissions")
    @EnforceAtLeastStudent
    public ResponseEntity<ModelingSubmissionResponseDTO> createModelingSubmission(@PathVariable long exerciseId,
            @Valid @RequestBody ModelingSubmissionRequestDTO modelingSubmission) {
        log.debug("REST request to create modeling submission for exercise {} (submitted {})", exerciseId, modelingSubmission.submitted());
        if (modelingSubmission.id() != null) {
            throw new BadRequestAlertException("A new modeling submission cannot already have an ID", ENTITY_NAME, "idExists");
        }
        return handleModelingSubmission(exerciseId, toModelingSubmission(modelingSubmission));
    }

    /**
     * PUT /exercises/{exerciseId}/modeling-submissions : Updates an existing modeling submission or creates a new one.
     * This function is called by the modeling editor for saving and submitting modeling submissions.
     * Submit specific handling occurs in the ModelingSubmissionService.handleModelingSubmission() and save() methods.
     *
     * @param exerciseId         the id of the exercise for which to init a participation
     * @param modelingSubmission the modelingSubmission to update
     * @return the ResponseEntity with status 200 (OK) and with body the updated modelingSubmission, or with status 400 (Bad Request) if the modelingSubmission is not valid, or
     *         with status 500 (Internal Server Error) if the modelingSubmission couldn't be updated
     */
    @PutMapping("exercises/{exerciseId}/modeling-submissions")
    @EnforceAtLeastStudent
    public ResponseEntity<ModelingSubmissionResponseDTO> updateModelingSubmission(@PathVariable long exerciseId,
            @Valid @RequestBody ModelingSubmissionRequestDTO modelingSubmission) {
        if (modelingSubmission.id() == null) {
            return createModelingSubmission(exerciseId, modelingSubmission);
        }
        return handleModelingSubmission(exerciseId, toModelingSubmission(modelingSubmission));
    }

    /**
     * Maps the request DTO to a transient modeling submission, copying only the client-editable fields. The participation
     * is resolved server-side from the exercise and the current user and is never taken from the request body; likewise
     * results are never accepted from the request (the service re-derives the Athena-fork decision from persisted state).
     *
     * @param modelingSubmissionDTO the request DTO
     * @return a transient modeling submission carrying only id, model, explanationText and submitted
     */
    private ModelingSubmission toModelingSubmission(ModelingSubmissionRequestDTO modelingSubmissionDTO) {
        ModelingSubmission modelingSubmission = new ModelingSubmission();
        modelingSubmission.setId(modelingSubmissionDTO.id());
        modelingSubmission.setModel(modelingSubmissionDTO.model());
        modelingSubmission.setExplanationText(modelingSubmissionDTO.explanationText());
        modelingSubmission.setSubmitted(Boolean.TRUE.equals(modelingSubmissionDTO.submitted()));
        return modelingSubmission;
    }

    @NonNull
    private ResponseEntity<ModelingSubmissionResponseDTO> handleModelingSubmission(Long exerciseId, ModelingSubmission modelingSubmission) {
        long start = System.currentTimeMillis();
        // Course roles are loaded with the user so the course-membership checks on this path (the submission
        // allowance check and the detail filtering) resolve in memory instead of each issuing its own query. This
        // is the autosave path, so it runs repeatedly per student per exercise.
        final var user = userRepository.getUserWithCourseRolesAndAuthorities();
        final var exercise = modelingExerciseRepository.findByIdElseThrow(exerciseId);

        StudentParticipationSubmitTargetDTO participationFromExamGate = null;
        if (exercise.isExamExercise()) {
            ExamSubmissionApi api = examSubmissionApi.orElseThrow(() -> new ExamApiNotPresentException(ExamSubmissionApi.class));
            // Apply further checks if it is an exam submission
            api.checkSubmissionAllowanceElseThrow(exercise, user);

            // Prevent multiple submissions (currently only for exam submissions). The gate modifies the submission in
            // place and returns the participation it resolved, so the save below does not have to read it again.
            participationFromExamGate = api.preventMultipleSubmissions(exercise, modelingSubmission, user);
        }

        // Check if the user is allowed to submit
        modelingSubmissionService.checkSubmissionAllowanceElseThrow(exercise, modelingSubmission, user);

        var saved = modelingSubmissionService.handleModelingSubmission(modelingSubmission, exercise, user, participationFromExamGate);
        modelingSubmission = saved.submission();
        long end = System.currentTimeMillis();
        log.info("save took {}ms for exercise {} and user {}", end - start, exerciseId, user.getLogin());
        // Include the participation owner: this is the student's own submission and the client checks participation
        // ownership (isOwnerOfParticipation) on the returned participation. hideDetails keeps the owner for the student.
        return ResponseEntity.ok(ModelingSubmissionResponseDTO.of(modelingSubmission, saved.participation()));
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
    @GetMapping("exercises/{exerciseId}/modeling-submissions")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<List<ModelingSubmissionResponseDTO>> getAllModelingSubmissions(@PathVariable Long exerciseId, @RequestParam(defaultValue = "false") boolean submittedOnly,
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
    @GetMapping("exercises/{exerciseId}/modeling-submissions/assessed-by-me")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<List<ModelingSubmissionResponseDTO>> getMyAssessedModelingSubmissions(@PathVariable Long exerciseId,
            @RequestParam(value = "correction-round", defaultValue = "0") int correctionRound) {
        return ResponseEntity.ok(getSubmissionList(exerciseId, false, true, correctionRound, false));
    }

    private List<ModelingSubmissionResponseDTO> getSubmissionList(Long exerciseId, boolean submittedOnly, boolean assessedByMe, int correctionRound, boolean includeParticipant) {
        return getSubmissionsForList(exerciseId, submittedOnly, assessedByMe, correctionRound).stream()
                .map(submission -> ModelingSubmissionResponseDTO.of((ModelingSubmission) submission, includeParticipant)).toList();
    }

    /**
     * Returns only the owner's model, without assessment data or assessment side effects.
     *
     * @param submissionId the submission to retrieve
     * @return the bare model
     */
    @GetMapping("modeling-submissions/{submissionId}")
    @EnforceAtLeastStudent
    public ResponseEntity<ModelingSubmissionResponseDTO> getModelingSubmission(@PathVariable Long submissionId) {
        var submission = modelingSubmissionRepository.findByIdElseThrow(submissionId);
        if (!(submission.getParticipation() instanceof StudentParticipation participation)) {
            throw new EntityNotFoundException("Student participation", "of modeling submission " + submissionId);
        }
        var user = userRepository.getUserWithAuthorities();
        if (!authCheckService.isAtLeastStudentForExercise(participation.getExercise(), user) || !authCheckService.isOwnerOfParticipation(participation, user)) {
            throw new AccessForbiddenException();
        }
        submission.setParticipation(null);
        submission.setResults(null);
        submission.setSubmissionDate(null);
        return ResponseEntity.ok(ModelingSubmissionResponseDTO.of(submission));
    }

    /**
     * GET /modeling-submissions/{submissionId}/for-assessment : Gets an existing modelingSubmission with result. If no result exists for this submission a new empty result object
     * might be created and assigned to the submission (when the user is at least a tutor).
     * In case an instructors calls, the resultId is used first. In case the resultId is not set, the correctionRound is used.
     * In case neither resultId nor correctionRound is set, the first correctionRound is used.
     *
     * @param submissionId    the id of the modelingSubmission to retrieve
     * @param correctionRound correction round for which we prepare the submission
     * @param resultId        the resultId for which we want to get the submission
     * @param withoutResults  No result will be created or loaded and the exercise won't be locked when this is set
     * @return the ResponseEntity with status 200 (OK) and with body the modelingSubmission for the given id, or with status 404 (Not Found) if the modelingSubmission could not be
     *         found
     */
    @FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
    @GetMapping("modeling-submissions/{submissionId}/for-assessment")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ModelingSubmissionResponseDTO> getModelingSubmissionForAssessment(@PathVariable Long submissionId,
            @RequestParam(value = "correction-round", defaultValue = "0") int correctionRound, @RequestParam(value = "resultId", required = false) Long resultId,
            @RequestParam(value = "withoutResults", defaultValue = "false") boolean withoutResults) {
        log.debug("REST request to get ModelingSubmission with id: {}", submissionId);

        var modelingSubmission = modelingSubmissionRepository.findByIdElseThrow(submissionId);
        if (!(modelingSubmission.getParticipation() instanceof StudentParticipation studentParticipation)) {
            throw new EntityNotFoundException("Student participation", "of modeling submission " + submissionId);
        }
        var modelingExercise = (ModelingExercise) studentParticipation.getExercise();

        final User user = userRepository.getUserWithAuthorities();

        authCheckService.checkIsAllowedToAssessExerciseElseThrow(modelingExercise, user, resultId);

        modelingSubmissionService.checkThatAssessmentIsPossibleElseThrow(modelingExercise, studentParticipation);
        modelingSubmissionService.checkCorrectionRoundIsValidElseThrow(modelingExercise, submissionId, correctionRound);

        // now we can assume the user is at least a tutor for the underlying exercise
        var gradingCriteria = gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(modelingExercise.getId());
        modelingExercise.setGradingCriteria(gradingCriteria);

        if (!withoutResults) {
            // load submission with results either by resultId or by correctionRound
            if (resultId != null) {
                // load the submission with additional needed properties
                modelingSubmission = (ModelingSubmission) submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(submissionId);
                // check if result exists
                Result result = modelingSubmission.getManualResultsById(resultId);
                if (result == null) {
                    return ResponseEntity.badRequest()
                            .headers(HeaderUtil.createFailureAlert(applicationName, true, "ModelingSubmission", "ResultNotFound", "No Result was found for the given ID."))
                            .body(null);
                }
            }
            else {
                // load and potentially lock the submission with additional needed properties by correctionRound
                modelingSubmission = modelingSubmissionService.lockAndGetModelingSubmission(submissionId, modelingExercise, correctionRound);
            }
        }

        // Make sure the exercise is connected to the participation in the json response
        studentParticipation.setExercise(modelingExercise);
        modelingSubmission.getParticipation().getExercise().setGradingCriteria(gradingCriteria);
        // prepare modelingSubmission for response
        modelingSubmissionService.hideDetails(modelingSubmission, user);
        // Don't remove results when they were not requested in the first place
        if (!withoutResults) {
            modelingSubmission.removeNotNeededResults(correctionRound, resultId);
        }

        // the assessment editor gates feedback suggestions on the course's Athena setting, which the reloads above drop
        courseAthenaConfigRepository.attachToCourseOf(modelingSubmission.getParticipation().getExercise());
        // Tutors must not see the student behind a submission (double-blind); instructors may.
        boolean includeStudent = authCheckService.isAtLeastInstructorForExercise(modelingExercise, user);
        return ResponseEntity.ok(ModelingSubmissionResponseDTO.of(modelingSubmission, includeStudent));
    }

    /**
     * GET /modeling-submission-without-assessment : get one modeling submission without assessment, for course exercises with first correction round and automatic
     * assessment enabled
     *
     * @param exerciseId      id of the exercise for which the modeling submission should be returned
     * @param lockSubmission  optional value to define if the submission should be locked and has the value of false if not set manually
     * @param correctionRound correctionRound for which submissions without a result should be returned
     * @return the ResponseEntity with status 200 (OK) and a modeling submission without assessment in body
     */
    @FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
    @GetMapping("exercises/{exerciseId}/modeling-submission-without-assessment")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<ModelingSubmissionResponseDTO> getModelingSubmissionWithoutAssessment(@PathVariable Long exerciseId,
            @RequestParam(value = "lock", defaultValue = "false") boolean lockSubmission, @RequestParam(value = "correction-round", defaultValue = "0") int correctionRound) {

        log.debug("REST request to get a modeling submission without assessment");
        final var exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        final var user = userRepository.getUserWithCourseRolesAndAuthorities();

        if (!(exercise instanceof final ModelingExercise modelingExercise)) {
            throw new BadRequestAlertException("The exerciseId does not belong to a modeling exercise", ENTITY_NAME, "wrongExerciseType");
        }

        final var isExamMode = modelingExercise.isExamExercise();

        // Check if tutors can start assessing the students submission
        this.modelingSubmissionService.checkIfExerciseDueDateIsReached(exercise);
        this.modelingSubmissionService.checkCorrectionRoundIsValidElseThrow(exercise, correctionRound);

        // Check if the limit of simultaneously locked submissions has been reached
        modelingSubmissionService.checkSubmissionLockLimit(exercise.getCourseViaExerciseGroupOrCourseMember().getId(), user.getId());

        var submission = modelingSubmissionService.findRandomSubmissionWithoutExistingAssessment(lockSubmission, correctionRound, modelingExercise, isExamMode).orElse(null);

        if (submission != null) {
            // needed to show the grading criteria in the assessment view
            Set<GradingCriterion> gradingCriteria = gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(exerciseId);
            modelingExercise.setGradingCriteria(gradingCriteria);
            // Make sure the exercise is connected to the participation in the json response
            submission.getParticipation().setExercise(modelingExercise);
            this.modelingSubmissionService.hideDetails(submission, user);
            courseAthenaConfigRepository.attachToCourseOf(modelingExercise);
        }

        // Tutors must not see the student behind a submission (double-blind); instructors may.
        boolean includeStudent = authCheckService.isAtLeastInstructorForExercise(modelingExercise, user);
        return ResponseEntity.ok(ModelingSubmissionResponseDTO.of(submission, includeStudent));
    }

    /**
     * Encapsulates the result of participation validation.
     * <p>
     * This record holds:
     * <ul>
     * <li>The validated {@link StudentParticipation} instance.</li>
     * <li>The associated {@link ModelingExercise} instance (validated to be non-null and correct type).</li>
     * <li>A flag indicating if the current user has at least teaching assistant permissions for the exercise.</li>
     * </ul>
     *
     * @param studentParticipation the validated student participation
     * @param modelingExercise     the validated modeling exercise
     * @param staffView            whether the endpoint selects the staff editor projection
     */
    private record ValidationResult(StudentParticipation studentParticipation, ModelingExercise modelingExercise, boolean staffView) {
    }

    /**
     * Validates a student's participation in a modeling exercise and checks if the current user has the necessary permissions to access it.
     * <p>
     * This method performs the following validations:
     * <ul>
     * <li>Ensures the participation exists and has a non-null exercise.</li>
     * <li>Ensures the exercise is of type {@link ModelingExercise}; otherwise, throws an exception.</li>
     * <li>Checks if the current user is the owner of the participation or has at least teaching assistant permissions.</li>
     * <li>If the exercise is an exam exercise, checks if the user is allowed to access the result based on exam timing.</li>
     * </ul>
     * Upon successful validation, it returns a {@link ValidationResult} containing the participation, the modeling exercise, and the permission flag.
     *
     * @param participationId the ID of the student participation to validate
     * @param staffView       whether to authorize the fixed staff editor audience
     * @return a {@link ValidationResult} containing the validated participation, modeling exercise, and permission flag
     * @throws BadRequestAlertException   if the participation has a null exercise or if the exercise is not a {@link ModelingExercise}
     * @throws AccessForbiddenException   if the user does not have the required access rights to view the participation
     * @throws ExamApiNotPresentException if the exam access API is required but not present
     */
    private ValidationResult validateParticipation(long participationId, boolean staffView) {
        var studentParticipation = studentParticipationRepository.findByIdWithLatestSubmissionsResultsFeedbackElseThrow(participationId);
        var user = userRepository.getUserWithAuthorities();
        var exercise = studentParticipation.getExercise();

        if (exercise == null) {
            throw new BadRequestAlertException("The exercise belonging to the student participation is null", ENTITY_NAME, "exerciseEmpty");
        }

        if (staffView) {
            authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.TEACHING_ASSISTANT, exercise, user);
        }
        if (!(exercise instanceof ModelingExercise modelingExercise)) {
            throw new BadRequestAlertException("The exercise of the student participation is not a modeling exercise", ENTITY_NAME, "wrongExerciseType");
        }

        if (!staffView && !authCheckService.isOwnerOfParticipation(studentParticipation, user)) {
            throw new AccessForbiddenException("You are not allowed to access this modeling submission.");
        }

        // Exam exercises cannot be seen by students between the endDate and the publishResultDate
        if (modelingExercise.isExamExercise()) {
            ExamAccessApi api = examAccessApi.orElseThrow(() -> new ExamApiNotPresentException(ExamAccessApi.class));
            if (staffView) {
                api.checkIfAllowedToGetExamResult(modelingExercise, studentParticipation, user);
            }
            else {
                api.checkIfOwnerAllowedToGetExamResult(modelingExercise, studentParticipation);
            }
        }
        return new ValidationResult(studentParticipation, modelingExercise, staffView);
    }

    /**
     * Returns the submission with data needed for the modeling editor, which includes the participation, the model and the result (if the assessment was already submitted).
     *
     * @param participationId the participationId for which to find the submission and data for the modeling editor
     * @return the ResponseEntity with the submission as body
     */
    @GetMapping("participations/{participationId}/latest-modeling-submission")
    @EnforceAtLeastStudent
    public ResponseEntity<ModelingSubmissionResponseDTO> getLatestModelingSubmission(@PathVariable long participationId) {
        return getLatestModelingSubmission(participationId, false);
    }

    /**
     * Returns the staff editor projection for the participation.
     *
     * @param participationId the participation to view
     * @return the staff editor data
     */
    @GetMapping("participations/{participationId}/latest-modeling-submission/for-staff")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ModelingSubmissionResponseDTO> getLatestModelingSubmissionForStaff(@PathVariable long participationId) {
        return getLatestModelingSubmission(participationId, true);
    }

    private ResponseEntity<ModelingSubmissionResponseDTO> getLatestModelingSubmission(long participationId, boolean staffView) {
        log.debug("REST request to get latest modeling submission for participation: {}", participationId);
        var validationResult = validateParticipation(participationId, staffView);
        var studentParticipation = validationResult.studentParticipation;
        var exercise = validationResult.modelingExercise;
        // Decided before the exercise is stripped below, as it resolves the course through the exam of an exam exercise
        boolean includeOwner = mayIncludeParticipationOwner(studentParticipation, exercise, staffView);

        Optional<Submission> optionalLatestSubmission = studentParticipation.findLatestSubmission();
        ModelingSubmission modelingSubmission;
        if (optionalLatestSubmission.isEmpty()) {
            // this should never happen as the submission is initialized along with the participation when the exercise is started
            modelingSubmission = new ModelingSubmission();
            modelingSubmission.setParticipation(studentParticipation);
        }
        else {
            // only try to get and set the model if the modelingSubmission existed before
            modelingSubmission = (ModelingSubmission) optionalLatestSubmission.get();
        }

        // Filter each result: a newer AI request must not make an older unfinished manual assessment visible.
        boolean assessmentPeriodOver = ExerciseDateService.isAfterAssessmentDueDate(exercise);
        List<Result> visibleResults = modelingSubmission.getResults().stream().filter(Objects::nonNull)
                .filter(result -> isResultVisibleInStudentEditor(result, assessmentPeriodOver)).toList();
        modelingSubmission.setResults(new LinkedHashSet<>(visibleResults));
        if (!staffView) {
            visibleResults.forEach(Result::filterSensitiveInformation);
        }
        else {
            visibleResults.stream().filter(result -> result.getAssessor() != null)
                    .forEach(result -> result.setAssessor(userRepository.findByIdElseThrow(result.getAssessor().getId())));
        }

        // make sure sensitive information are not sent to the client
        exercise.filterSensitiveInformation();
        if (exercise.isExamExercise()) {
            exercise.getExerciseGroup().setExam(null);
        }

        // The editor is the owning student (or a tutor viewing it): include the participation owner so the client can
        // verify ownership (individual: participation.student.login, team: participation.team.students[*].login). The
        // masked/filtered entity is mapped here, so the exercise carries no sensitive information and, for exams, the
        // exercise group carries no exam.
        return ResponseEntity.ok(ModelingSubmissionResponseDTO.of(modelingSubmission, includeOwner));
    }

    /**
     * The participation owner is part of the response for the owner and for instructors, but not for tutors who view the participation of somebody else.
     */
    private boolean mayIncludeParticipationOwner(StudentParticipation participation, ModelingExercise exercise, boolean staffView) {
        if (!staffView) {
            return true;
        }
        User user = userRepository.getUser();
        return authCheckService.isAtLeastInstructorForExercise(exercise, user) || authCheckService.isOwnerOfParticipation(participation, user);
    }

    /**
     * GET /participations/{participationId}/submissions-with-results : get submissions with results for a particular student participation.
     * When the assessment period is not over yet, only submissions with Athena results are returned.
     * When the assessment period is over, both Athena and normal results are returned.
     *
     * @param participationId the id of the participation for which to get the submissions with results
     * @return the ResponseEntity with status 200 (OK) and with body the list of submissions with results and feedbacks, or with status 404 (Not Found) if the participation could
     *         not be found
     */
    @GetMapping("participations/{participationId}/submissions-with-results")
    @EnforceAtLeastStudent
    public ResponseEntity<List<ModelingSubmissionResponseDTO>> getSubmissionsWithResultsForParticipation(@PathVariable long participationId) {
        return getSubmissionsWithResultsForParticipation(participationId, false);
    }

    /**
     * Returns the staff editor projection for the participation.
     *
     * @param participationId the participation to view
     * @return the staff editor data
     */
    @GetMapping("participations/{participationId}/submissions-with-results/for-staff")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<List<ModelingSubmissionResponseDTO>> getSubmissionsWithResultsForParticipationForStaff(@PathVariable long participationId) {
        return getSubmissionsWithResultsForParticipation(participationId, true);
    }

    private ResponseEntity<List<ModelingSubmissionResponseDTO>> getSubmissionsWithResultsForParticipation(long participationId, boolean staffView) {
        log.debug("REST request to get submissions with results for participation: {}", participationId);

        var validationResult = validateParticipation(participationId, staffView);
        var studentParticipation = validationResult.studentParticipation;
        Comparator<Result> resultsByMostRecentCompletion = Comparator.comparing(Result::getCompletionDate, Comparator.nullsFirst(Comparator.naturalOrder())).reversed();
        boolean assessmentPeriodOver = ExerciseDateService.isAfterAssessmentDueDate(validationResult.modelingExercise);

        // Get the submissions associated with the participation
        Set<Submission> submissions = studentParticipation.getSubmissions();

        // Filter submissions to only include those with relevant results
        List<Submission> submissionsWithResults = submissions.stream().filter(submission -> {

            submission.setParticipation(studentParticipation);

            // Filter results within each submission based on assessment type and period
            List<Result> filteredResults = submission.getResults().stream().filter(Objects::nonNull)
                    .filter(result -> validationResult.staffView || isResultVisibleInStudentEditor(result, assessmentPeriodOver)).peek(Result::filterSensitiveInformation)
                    .sorted(resultsByMostRecentCompletion).toList();

            // Set filtered results back into the submission if any results remain after filtering
            if (!filteredResults.isEmpty()) {
                // A LinkedHashSet because the results were just sorted for the client and that order has to survive.
                submission.setResults(new LinkedHashSet<>(filteredResults));
                return true; // Include submission as it has relevant results
            }
            return false;
        }).toList();

        if (!staffView) {
            var exercise = validationResult.modelingExercise;
            exercise.filterSensitiveInformation();
            if (exercise.isExamExercise()) {
                exercise.getExerciseGroup().setExam(null);
            }
        }

        // The consumer is the owning student's modeling editor (feedback timeline); include the participation owner so the
        // client can promote an element to the active editor submission and verify ownership.
        boolean includeOwner = mayIncludeParticipationOwner(studentParticipation, validationResult.modelingExercise, staffView);
        List<ModelingSubmissionResponseDTO> submissionDTOs = submissionsWithResults.stream()
                .map(submission -> ModelingSubmissionResponseDTO.of((ModelingSubmission) submission, includeOwner)).toList();
        return ResponseEntity.ok().body(submissionDTOs);
    }

    private static boolean isResultVisibleInStudentEditor(Result result, boolean assessmentPeriodOver) {
        return result.getAssessmentType() == AssessmentType.AUTOMATIC_ATHENA || assessmentPeriodOver && result.getCompletionDate() != null && result.getAssessor() != null;
    }
}
