package de.tum.cit.aet.artemis.modeling.web;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import jakarta.validation.Valid;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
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
import de.tum.cit.aet.artemis.assessment.repository.GradingCriterionRepository;
import de.tum.cit.aet.artemis.core.config.openapi.NullableSuccessBody;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastTutorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.HeaderUtil;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.course.repository.CourseAthenaConfigRepository;
import de.tum.cit.aet.artemis.exam.api.ExamAccessApi;
import de.tum.cit.aet.artemis.exam.api.ExamSubmissionApi;
import de.tum.cit.aet.artemis.exam.config.ExamApiNotPresentException;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationContextDTO;
import de.tum.cit.aet.artemis.exercise.dto.ResultWithFeedbackDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentParticipationSubmitTargetDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionResultRowDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.exercise.service.SubmissionViewService;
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

    private final SubmissionViewService submissionViewService;

    public ModelingSubmissionResource(SubmissionRepository submissionRepository, ModelingSubmissionService modelingSubmissionService,
            ModelingExerciseRepository modelingExerciseRepository, AuthorizationCheckService authCheckService, UserRepository userRepository, ExerciseRepository exerciseRepository,
            GradingCriterionRepository gradingCriterionRepository, Optional<ExamSubmissionApi> examSubmissionApi, StudentParticipationRepository studentParticipationRepository,
            ModelingSubmissionRepository modelingSubmissionRepository, Optional<ExamAccessApi> examAccessApi, CourseAthenaConfigRepository courseAthenaConfigRepository,
            SubmissionViewService submissionViewService) {
        super(submissionRepository, authCheckService, userRepository, exerciseRepository, modelingSubmissionService, studentParticipationRepository);
        this.courseAthenaConfigRepository = courseAthenaConfigRepository;
        this.modelingSubmissionService = modelingSubmissionService;
        this.modelingExerciseRepository = modelingExerciseRepository;
        this.gradingCriterionRepository = gradingCriterionRepository;
        this.examSubmissionApi = examSubmissionApi;
        this.modelingSubmissionRepository = modelingSubmissionRepository;
        this.examAccessApi = examAccessApi;
        this.submissionViewService = submissionViewService;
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
        return getSubmissionsForList(exerciseId, ExerciseType.MODELING, submittedOnly, assessedByMe, correctionRound).stream()
                .map(submission -> ModelingSubmissionResponseDTO.ofForList(submission, includeParticipant, assessedByMe)).toList();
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
        if (!authCheckService.isAtLeastStudentForExercise(participation.getExercise(), null) || !authCheckService.isOwnerOfParticipation(participation, null)) {
            throw new AccessForbiddenException();
        }
        submission.setParticipation(null);
        submission.setResults(null);
        submission.setSubmissionDate(null);
        return ResponseEntity.ok(ModelingSubmissionResponseDTO.of(submission));
    }

    /**
     * GET /modeling-submissions/{submissionId}/for-assessment : get the submission with a specific assessment, which only instructors may select.
     *
     * @param submissionId the id of the modelingSubmission to retrieve
     * @param resultId     the id of the assessment
     * @return the ResponseEntity with status 200 (OK) and with body the modelingSubmission for the given id, or with status 404 (Not Found) if the modelingSubmission could not be
     *         found
     */
    @FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
    @GetMapping("modeling-submissions/{submissionId}/for-assessment")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ModelingSubmissionResponseDTO> getModelingSubmissionForAssessment(@PathVariable Long submissionId, @RequestParam Long resultId) {
        log.debug("REST request to get ModelingSubmission with id: {}", submissionId);
        final User user = userRepository.getUserWithAuthorities();
        var modelingExercise = findExerciseToAssessElseThrow(submissionId, user, resultId);

        var modelingSubmission = (ModelingSubmission) submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(submissionId);
        if (modelingSubmission.getManualResultsById(resultId) == null) {
            return ResponseEntity.badRequest()
                    .headers(HeaderUtil.createFailureAlert(applicationName, true, "ModelingSubmission", "ResultNotFound", "No Result was found for the given ID.")).body(null);
        }
        return assessmentResponse(modelingSubmission, modelingExercise, user);
    }

    /**
     * POST /modeling-submissions/{submissionId}/lock : open the submission for assessment and lock it for the current user, unless another assessor already works on it.
     *
     * @param submissionId    the id of the modelingSubmission to assess
     * @param correctionRound the correction round of the assessment
     * @return the ResponseEntity with status 200 (OK) and with body the modelingSubmission for the given id, or with status 404 (Not Found) if the modelingSubmission could not be
     *         found
     */
    @FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
    @PostMapping("modeling-submissions/{submissionId}/lock")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ModelingSubmissionResponseDTO> lockModelingSubmission(@PathVariable Long submissionId,
            @RequestParam(value = "correction-round", defaultValue = "0") int correctionRound) {
        log.debug("REST request to lock ModelingSubmission with id: {}", submissionId);
        final User user = userRepository.getUserWithAuthorities();
        var modelingExercise = findExerciseToAssessElseThrow(submissionId, user, null);
        modelingSubmissionService.checkCorrectionRoundIsValidElseThrow(modelingExercise, submissionId, correctionRound);

        var modelingSubmission = modelingSubmissionService.lockAndGetModelingSubmission(submissionId, modelingExercise, correctionRound);
        modelingSubmission.removeNotNeededResults(correctionRound);
        return assessmentResponse(modelingSubmission, modelingExercise, user);
    }

    private ModelingExercise findExerciseToAssessElseThrow(long submissionId, User user, @Nullable Long resultId) {
        if (!(modelingSubmissionRepository.findByIdElseThrow(submissionId).getParticipation() instanceof StudentParticipation studentParticipation)) {
            throw new EntityNotFoundException("Student participation", "of modeling submission " + submissionId);
        }
        var modelingExercise = (ModelingExercise) studentParticipation.getExercise();
        authCheckService.checkIsAllowedToAssessExerciseElseThrow(modelingExercise, user, resultId);
        modelingSubmissionService.checkThatAssessmentIsPossibleElseThrow(modelingExercise, studentParticipation);
        return modelingExercise;
    }

    private ResponseEntity<ModelingSubmissionResponseDTO> assessmentResponse(ModelingSubmission modelingSubmission, ModelingExercise modelingExercise, User user) {
        // needed to show the grading criteria in the assessment view
        modelingSubmission.getParticipation().getExercise().setGradingCriteria(gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(modelingExercise.getId()));
        modelingSubmissionService.hideDetails(modelingSubmission, user);

        // the assessment editor gates feedback suggestions on the course's Athena setting
        CourseAthenaConfigDTO athenaConfig = courseAthenaConfigRepository.findConfigForExercise(modelingExercise);
        // Tutors must not see the student behind a submission (double-blind); instructors may.
        boolean includeStudent = authCheckService.isAtLeastInstructorForExercise(modelingExercise, user);
        return ResponseEntity.ok(ModelingSubmissionResponseDTO.of(modelingSubmission, includeStudent, athenaConfig));
    }

    /**
     * GET /modeling-submission-without-assessment : get one modeling submission without assessment, for course exercises with first correction round and automatic
     * assessment enabled
     *
     * @param exerciseId      id of the exercise for which the modeling submission should be returned
     * @param correctionRound correctionRound for which submissions without a result should be returned
     * @return the ResponseEntity with status 200 (OK) and a modeling submission without assessment in body, which is empty when none is left
     */
    @FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
    @GetMapping("exercises/{exerciseId}/modeling-submission-without-assessment")
    @EnforceAtLeastTutorInExercise
    @NullableSuccessBody
    public ResponseEntity<ModelingSubmissionResponseDTO> getModelingSubmissionWithoutAssessment(@PathVariable Long exerciseId,
            @RequestParam(value = "correction-round", defaultValue = "0") int correctionRound) {
        log.debug("REST request to get a modeling submission without assessment");
        final var user = userRepository.getUserWithCourseRolesAndAuthorities();
        final var modelingExercise = findExerciseWithNextSubmissionElseThrow(exerciseId, correctionRound, user);
        return nextSubmissionResponse(modelingSubmissionService.findRandomSubmissionWithoutExistingAssessment(correctionRound, modelingExercise), modelingExercise, user);
    }

    /**
     * POST /modeling-submission-without-assessment/lock : select one modeling submission without assessment and lock it for the current user.
     *
     * @param exerciseId      id of the exercise for which the modeling submission should be returned
     * @param correctionRound correctionRound for which submissions without a result should be returned
     * @return the ResponseEntity with status 200 (OK) and the locked modeling submission in body, which is empty when none is left
     */
    @FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
    @PostMapping("exercises/{exerciseId}/modeling-submission-without-assessment/lock")
    @EnforceAtLeastTutorInExercise
    @NullableSuccessBody
    public ResponseEntity<ModelingSubmissionResponseDTO> lockModelingSubmissionWithoutAssessment(@PathVariable Long exerciseId,
            @RequestParam(value = "correction-round", defaultValue = "0") int correctionRound) {
        log.debug("REST request to lock a modeling submission without assessment");
        final var user = userRepository.getUserWithCourseRolesAndAuthorities();
        final var modelingExercise = findExerciseWithNextSubmissionElseThrow(exerciseId, correctionRound, user);
        return nextSubmissionResponse(modelingSubmissionService.lockRandomSubmissionWithoutExistingAssessment(correctionRound, modelingExercise), modelingExercise, user);
    }

    private ModelingExercise findExerciseWithNextSubmissionElseThrow(long exerciseId, int correctionRound, User user) {
        if (!(exerciseRepository.findByIdElseThrow(exerciseId) instanceof final ModelingExercise modelingExercise)) {
            throw new BadRequestAlertException("The exerciseId does not belong to a modeling exercise", ENTITY_NAME, "wrongExerciseType");
        }
        // Check if tutors can start assessing the students submission
        modelingSubmissionService.checkIfExerciseDueDateIsReached(modelingExercise);
        modelingSubmissionService.checkCorrectionRoundIsValidElseThrow(modelingExercise, correctionRound);

        // Check if the limit of simultaneously locked submissions has been reached
        modelingSubmissionService.checkSubmissionLockLimit(modelingExercise.getCourseViaExerciseGroupOrCourseMember().getId(), user.getId());
        return modelingExercise;
    }

    private ResponseEntity<ModelingSubmissionResponseDTO> nextSubmissionResponse(Optional<ModelingSubmission> submission, ModelingExercise modelingExercise, User user) {
        if (submission.isEmpty()) {
            return ResponseEntity.ok(null);
        }
        // Make sure the exercise is connected to the participation in the json response
        submission.get().getParticipation().setExercise(modelingExercise);
        return assessmentResponse(submission.get(), modelingExercise, user);
    }

    /**
     * A participation that the current user may view in the modeling editor.
     *
     * @param context      the participation with its modeling exercise
     * @param includeOwner whether this viewer may see the participation owner
     */
    private record EditorContext(ParticipationContextDTO context, boolean includeOwner) {
    }

    /**
     * Reads a participation in a modeling exercise and checks that the current user may view its submissions: students only their own ones, and those of an exam only
     * depending on its dates.
     *
     * @param participationId the ID of the student participation
     * @param staffView       whether to authorize the fixed staff editor audience
     * @return the participation, with its exercise not yet filtered for the viewer
     * @throws BadRequestAlertException   if the exercise is not a modeling exercise
     * @throws AccessForbiddenException   if the user does not have the required access rights to view the participation
     * @throws ExamApiNotPresentException if the exam access API is required but not present
     */
    private EditorContext findEditorContextElseThrow(long participationId, boolean staffView) {
        var context = submissionViewService.findContextElseThrow(participationId, staffView);
        if (context.exercise().exerciseType() != ExerciseType.MODELING) {
            throw new BadRequestAlertException("The exercise of the student participation is not a modeling exercise", ENTITY_NAME, "wrongExerciseType");
        }

        String login = SecurityUtils.getCurrentUserLogin().orElseThrow();
        boolean isOwner = context.isOwnedBy(login);
        if (!staffView && !isOwner) {
            throw new AccessForbiddenException("You are not allowed to access this modeling submission.");
        }

        // Exam exercises cannot be seen by students between the endDate and the publishResultDate
        if (context.exercise().isExamExercise()) {
            ExamAccessApi api = examAccessApi.orElseThrow(() -> new ExamApiNotPresentException(ExamAccessApi.class));
            if (staffView) {
                api.checkIfAllowedToGetExamResult(context, login);
            }
            else {
                api.checkIfOwnerAllowedToGetExamResult(context);
            }
        }
        return new EditorContext(context, isOwner || authCheckService.isAtLeastInstructorInExercise(context.exercise().id()));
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
        var editorContext = findEditorContextElseThrow(participationId, staffView);
        ParticipationContextDTO context = editorContext.context();

        // Use the same tie and missing-date rules as the history view. Only the selected model needs feedback.
        var latestSubmission = modelingSubmissionRepository.findEditorSubmissionDates(participationId).stream()
                .max((a, b) -> Submission.compareSubmissionDates(a.submissionDate(), a.id(), b.submissionDate(), b.id()))
                .flatMap(row -> submissionRepository.findRowById(row.id()));
        // Filter each result: a newer AI request must not make an older unfinished manual assessment visible.
        boolean assessmentPeriodOver = ExerciseDateService.isAfterAssessmentDueDate(context.exercise());
        var submission = latestSubmission.map(row -> submissionViewService.withResults(List.of(row)).getFirst())
                .map(row -> row.withResults(row.results().stream().filter(result -> isResultVisibleInStudentEditor(result.result(), assessmentPeriodOver))
                        .map(result -> staffView ? result : result.withoutSensitiveInformation()).toList()))
                .orElse(null);

        // The editor is the owning student (or a tutor viewing it): include the participation owner so the client can
        // verify ownership (individual: participation.student.login, team: participation.team.students[*].login). The
        // exercise carries no sensitive information and, for exams, the exercise group carries no exam.
        var visibleContext = context.withExercise(context.exercise().withoutSensitiveInformation().withoutExam());
        return ResponseEntity.ok(ModelingSubmissionResponseDTO.ofForEditor(submission, visibleContext, editorContext.includeOwner()));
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

        var editorContext = findEditorContextElseThrow(participationId, staffView);
        ParticipationContextDTO context = editorContext.context();
        Comparator<ResultWithFeedbackDTO> resultsByMostRecentCompletion = Comparator
                .comparing((ResultWithFeedbackDTO result) -> result.result().completionDate(), Comparator.nullsFirst(Comparator.naturalOrder())).reversed();
        boolean assessmentPeriodOver = ExerciseDateService.isAfterAssessmentDueDate(context.exercise());

        // Only include submissions with results that the viewer may see
        var submissionsWithResults = submissionViewService.withResults(submissionRepository.findRowsByParticipationId(participationId)).stream()
                .map(submission -> submission
                        .withResults(submission.results().stream().filter(result -> staffView || isResultVisibleInStudentEditor(result.result(), assessmentPeriodOver))
                                .map(ResultWithFeedbackDTO::withoutSensitiveInformation).sorted(resultsByMostRecentCompletion).toList()))
                .filter(submission -> !submission.results().isEmpty()).toList();

        var visibleContext = staffView ? context : context.withExercise(context.exercise().withoutSensitiveInformation().withoutExam());

        // The consumer is the owning student's modeling editor (feedback timeline); include the participation owner so the
        // client can promote an element to the active editor submission and verify ownership.
        List<ModelingSubmissionResponseDTO> submissionDTOs = submissionsWithResults.stream()
                .map(submission -> ModelingSubmissionResponseDTO.ofForEditor(submission, visibleContext, editorContext.includeOwner())).toList();
        return ResponseEntity.ok().body(submissionDTOs);
    }

    private static boolean isResultVisibleInStudentEditor(SubmissionResultRowDTO result, boolean assessmentPeriodOver) {
        return result.isAthenaBased() || assessmentPeriodOver && result.isAssessed();
    }
}
