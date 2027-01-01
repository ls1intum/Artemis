package de.tum.cit.aet.artemis.text.web;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;

import jakarta.validation.Valid;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Pageable;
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
import de.tum.cit.aet.artemis.core.dto.UserNameDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastTutorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.course.repository.CourseAthenaConfigRepository;
import de.tum.cit.aet.artemis.exam.api.ExamSubmissionApi;
import de.tum.cit.aet.artemis.exam.config.ExamApiNotPresentException;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDataDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseParticipationRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentParticipationDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentParticipationSubmitTargetDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseDataRepository;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.exercise.web.AbstractSubmissionResource;
import de.tum.cit.aet.artemis.plagiarism.api.PlagiarismAccessApi;
import de.tum.cit.aet.artemis.text.config.TextEnabled;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.dto.TextExerciseResponseDTO;
import de.tum.cit.aet.artemis.text.dto.TextParticipationDTO;
import de.tum.cit.aet.artemis.text.dto.TextSubmissionRequestDTO;
import de.tum.cit.aet.artemis.text.dto.TextSubmissionResponseDTO;
import de.tum.cit.aet.artemis.text.dto.TextSubmissionWithoutAssessmentDTO;
import de.tum.cit.aet.artemis.text.repository.TextExerciseRepository;
import de.tum.cit.aet.artemis.text.repository.TextSubmissionRepository;
import de.tum.cit.aet.artemis.text.service.TextAssessmentService;
import de.tum.cit.aet.artemis.text.service.TextSubmissionService;

/**
 * REST controller for managing TextSubmission.
 */
@Conditional(TextEnabled.class)
@Lazy
@FeatureUsage(UserFeature.TEXT_EXERCISES)
@RestController
@RequestMapping("api/text/")
public class TextSubmissionResource extends AbstractSubmissionResource {

    private static final String ENTITY_NAME = "textSubmission";

    private static final Logger log = LoggerFactory.getLogger(TextSubmissionResource.class);

    /**
     * Only report the stage breakdown of a submission when it took at least this long, so a healthy system stays quiet.
     */
    private static final long SLOW_SUBMISSION_LOG_THRESHOLD_MILLIS = 200;

    private final TextSubmissionRepository textSubmissionRepository;

    private final ExerciseRepository exerciseRepository;

    private final TextExerciseRepository textExerciseRepository;

    private final AuthorizationCheckService authCheckService;

    private final TextSubmissionService textSubmissionService;

    private final TextAssessmentService textAssessmentService;

    private final UserRepository userRepository;

    private final GradingCriterionRepository gradingCriterionRepository;

    private final Optional<ExamSubmissionApi> examSubmissionApi;

    private final Optional<PlagiarismAccessApi> plagiarismAccessApi;

    private final ExerciseDateService exerciseDateService;

    private final CourseAthenaConfigRepository courseAthenaConfigRepository;

    private final ExerciseDataRepository exerciseDataRepository;

    private final TeamRepository teamRepository;

    public TextSubmissionResource(SubmissionRepository submissionRepository, TextSubmissionRepository textSubmissionRepository, ExerciseRepository exerciseRepository,
            TextExerciseRepository textExerciseRepository, AuthorizationCheckService authCheckService, TextSubmissionService textSubmissionService, UserRepository userRepository,
            StudentParticipationRepository studentParticipationRepository, GradingCriterionRepository gradingCriterionRepository, TextAssessmentService textAssessmentService,
            Optional<ExamSubmissionApi> examSubmissionApi, Optional<PlagiarismAccessApi> plagiarismAccessApi, ExerciseDateService exerciseDateService,
            CourseAthenaConfigRepository courseAthenaConfigRepository, ExerciseDataRepository exerciseDataRepository, TeamRepository teamRepository) {
        super(submissionRepository, authCheckService, userRepository, exerciseRepository, textSubmissionService, studentParticipationRepository);
        this.textSubmissionRepository = textSubmissionRepository;
        this.exerciseRepository = exerciseRepository;
        this.textExerciseRepository = textExerciseRepository;
        this.authCheckService = authCheckService;
        this.textSubmissionService = textSubmissionService;
        this.userRepository = userRepository;
        this.gradingCriterionRepository = gradingCriterionRepository;
        this.textAssessmentService = textAssessmentService;
        this.examSubmissionApi = examSubmissionApi;
        this.plagiarismAccessApi = plagiarismAccessApi;
        this.exerciseDateService = exerciseDateService;
        this.courseAthenaConfigRepository = courseAthenaConfigRepository;
        this.exerciseDataRepository = exerciseDataRepository;
        this.teamRepository = teamRepository;
    }

    /**
     * POST /exercises/{exerciseId}/text-submissions : Create a new textSubmission. This is called when a student saves their answer
     *
     * @param exerciseId        the id of the exercise for which to init a participation
     * @param textSubmissionDTO the text submission to create
     * @return the ResponseEntity with status 200 (OK) and the Result as its body, or with status 4xx if the request is invalid
     */
    @PostMapping("exercises/{exerciseId}/text-submissions")
    @EnforceAtLeastStudent
    public ResponseEntity<TextSubmissionResponseDTO> createTextSubmission(@PathVariable Long exerciseId, @Valid @RequestBody TextSubmissionRequestDTO textSubmissionDTO) {
        log.debug("REST request to save text submission for exercise {} (language {}, submitted {})", exerciseId, textSubmissionDTO.language(), textSubmissionDTO.submitted());
        if (textSubmissionDTO.id() != null) {
            throw new BadRequestAlertException("A new text submission cannot already have an ID", ENTITY_NAME, "idExists");
        }
        return handleTextSubmission(exerciseId, toTextSubmission(textSubmissionDTO));
    }

    /**
     * PUT /exercises/{exerciseId}/text-submissions : Updates an existing text submission or creates a new one.
     * This function is called by the text editor for saving and submitting text submissions.
     * The submit specific handling occurs in the TextSubmissionService.createTextSubmission() and save() methods.
     *
     * @param exerciseId        the id of the exercise for which to init a participation
     * @param textSubmissionDTO the text submission to update
     * @return the ResponseEntity with status 200 (OK) and with body the updated textSubmission, or with status 400 (Bad Request) if the textSubmission is not valid, or with status
     *         500 (Internal Server Error) if the textSubmission couldn't be updated
     */
    @PutMapping("exercises/{exerciseId}/text-submissions")
    @EnforceAtLeastStudent
    public ResponseEntity<TextSubmissionResponseDTO> updateTextSubmission(@PathVariable long exerciseId, @Valid @RequestBody TextSubmissionRequestDTO textSubmissionDTO) {
        log.debug("REST request to update text submission {} for exercise {} (language {}, submitted {})", textSubmissionDTO.id(), exerciseId, textSubmissionDTO.language(),
                textSubmissionDTO.submitted());
        if (textSubmissionDTO.id() == null) {
            return createTextSubmission(exerciseId, textSubmissionDTO);
        }
        final TextSubmission textSubmission = toTextSubmission(textSubmissionDTO);
        return handleTextSubmission(exerciseId, textSubmission);
    }

    /**
     * Maps the request DTO to a transient text submission, copying only the client-editable fields. The participation is
     * resolved server-side from the exercise and the current user and is never taken from the request body.
     *
     * @param textSubmissionDTO the request DTO
     * @return a transient text submission carrying only id, text, language and submitted
     */
    private TextSubmission toTextSubmission(TextSubmissionRequestDTO textSubmissionDTO) {
        TextSubmission textSubmission = new TextSubmission();
        textSubmission.setId(textSubmissionDTO.id());
        textSubmission.setText(textSubmissionDTO.text());
        textSubmission.setLanguage(textSubmissionDTO.language());
        textSubmission.setSubmitted(Boolean.TRUE.equals(textSubmissionDTO.submitted()));
        return textSubmission;
    }

    @NonNull
    private ResponseEntity<TextSubmissionResponseDTO> handleTextSubmission(long exerciseId, TextSubmission textSubmission) {
        long start = System.currentTimeMillis();
        // Course roles are loaded with the user so the course-membership checks on this path (the submission
        // allowance check and the detail filtering) resolve in memory instead of each issuing its own query. This
        // is the autosave path, so it runs repeatedly per student per exercise.
        long stageStart = System.nanoTime();
        final var user = userRepository.getUserWithCourseRolesAndAuthorities();
        long userNanos = System.nanoTime() - stageStart;

        stageStart = System.nanoTime();
        final var exercise = textExerciseRepository.findByIdElseThrow(exerciseId);
        long exerciseNanos = System.nanoTime() - stageStart;

        stageStart = System.nanoTime();
        StudentParticipationSubmitTargetDTO participationFromExamGate = null;
        if (exercise.isExamExercise()) {
            ExamSubmissionApi api = examSubmissionApi.orElseThrow(() -> new ExamApiNotPresentException(ExamSubmissionApi.class));

            // Apply further checks if it is an exam submission
            api.checkSubmissionAllowanceElseThrow(exercise, user);

            // Prevent multiple submissions (currently only for exam submissions). The gate modifies the submission in
            // place and returns the participation it resolved, so the save below does not have to read it again.
            participationFromExamGate = api.preventMultipleSubmissions(exercise, textSubmission, user);
        }
        long examChecksNanos = System.nanoTime() - stageStart;

        stageStart = System.nanoTime();
        // Check if the user is allowed to submit
        textSubmissionService.checkSubmissionAllowanceElseThrow(exercise, textSubmission, user);
        long allowanceNanos = System.nanoTime() - stageStart;

        stageStart = System.nanoTime();
        var saved = textSubmissionService.handleTextSubmission(textSubmission, exercise, user, participationFromExamGate);
        textSubmission = saved.submission();
        long saveNanos = System.nanoTime() - stageStart;
        long end = System.currentTimeMillis();
        // A slow autosave is worth attributing to a stage rather than guessing at, so the breakdown names which of them
        // took the time.
        if (end - start >= SLOW_SUBMISSION_LOG_THRESHOLD_MILLIS) {
            log.info("Slow text submission for exercise {}: {} ms total (user {} ms, exercise {} ms, exam checks {} ms, allowance {} ms, save {} ms)", exerciseId, end - start,
                    userNanos / 1_000_000, exerciseNanos / 1_000_000, examChecksNanos / 1_000_000, allowanceNanos / 1_000_000, saveNanos / 1_000_000);
        }
        log.info("handleTextSubmission took {}ms for exercise {} and user {}", end - start, exerciseId, user.getLogin());
        // Include the student: this is the student's own submission and the client checks participation ownership
        // (isOwnerOfParticipation) on the returned participation. hideDetails keeps the participant for the owner.
        return ResponseEntity.ok(TextSubmissionResponseDTO.of(textSubmission, saved.participation()));
    }

    /**
     * GET /text-submissions/:id : get the "id" textSubmission.
     *
     * @param submissionId the id of the textSubmission to retrieve
     * @return the ResponseEntity with status 200 (OK) and with body the textSubmission, or with status 404 (Not Found)
     */
    @GetMapping("text-submissions/{submissionId}")
    @EnforceAtLeastStudent
    public ResponseEntity<TextSubmissionResponseDTO> getTextSubmissionWithResults(@PathVariable long submissionId) {
        log.debug("REST request to get text submission: {}", submissionId);
        var textSubmission = textSubmissionRepository.findRowByIdElseThrow(submissionId);
        var participation = studentParticipationRepository.findRowBySubmissionId(submissionId)
                .orElseThrow(() -> new AccessForbiddenException("The user is not the owner of the submission."));

        checkSubmissionAccessForStudent(submissionId, participation);
        checkPotentialPlagiarismCaseForStudent(submissionId, participation.exerciseId());
        return ResponseEntity.ok(TextSubmissionResponseDTO.ofAnonymous(textSubmission));
    }

    /**
     * Returns the full text submission for staff in its owning exercise.
     *
     * @param submissionId the submission to retrieve
     * @return the staff submission projection
     */
    @GetMapping("text-submissions/{submissionId}/for-staff")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<TextSubmissionResponseDTO> getTextSubmissionForStaff(@PathVariable long submissionId) {
        var submission = textSubmissionRepository.findRowByIdElseThrow(submissionId);
        var exerciseParticipation = studentParticipationRepository.findRowBySubmissionId(submissionId)
                .orElseThrow(() -> new EntityNotFoundException("Student participation", "of text submission " + submissionId));
        ParticipationRowDTO participation = exerciseParticipation.participation();
        var exercise = exerciseDataRepository.findByIdElseThrow(exerciseParticipation.exerciseId());
        long courseId = exercise.courseOrExamCourse().id();
        if (!authCheckService.isAtLeastTeachingAssistantInExercise(exercise.fields().id())) {
            throw new AccessForbiddenException("Course", courseId);
        }

        // Tutors must not see the student behind a submission (double-blind); instructors and the owner may.
        boolean includeStudent = true;
        TeamDTO team = participation.team();
        if (!authCheckService.isAtLeastInstructorInExercise(exercise.fields().id())) {
            List<UserNameDTO> teamMembers = findTeamMembers(participation);
            includeStudent = isOwnedBy(participation, teamMembers, userRepository.getUser().getLogin());
            team = team == null || !includeStudent ? null : new TeamDTO(team.id(), team.name(), team.shortName(), teamMembers);
        }
        var participationDTO = StudentParticipationDTO.of(participation, includeStudent).withExerciseAndTeam(exercise.toParticipationExerciseDTO(), team);
        return ResponseEntity.ok(TextSubmissionResponseDTO.of(submission, participationDTO, submissionRepository.findResultRowsBySubmissionIds(List.of(submissionId))));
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
    @GetMapping("exercises/{exerciseId}/text-submissions")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<List<TextSubmissionResponseDTO>> getAllTextSubmissions(@PathVariable Long exerciseId, @RequestParam(defaultValue = "false") boolean submittedOnly,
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
    @GetMapping("exercises/{exerciseId}/text-submissions/assessed-by-me")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<List<TextSubmissionResponseDTO>> getMyAssessedTextSubmissions(@PathVariable Long exerciseId,
            @RequestParam(value = "correction-round", defaultValue = "0") int correctionRound) {
        return ResponseEntity.ok(getSubmissionList(exerciseId, false, true, correctionRound, false));
    }

    private List<TextSubmissionResponseDTO> getSubmissionList(Long exerciseId, boolean submittedOnly, boolean assessedByMe, int correctionRound, boolean includeParticipant) {
        return getSubmissionsForList(exerciseId, ExerciseType.TEXT, submittedOnly, assessedByMe, correctionRound).stream()
                .map(submission -> TextSubmissionResponseDTO.ofForList(submission, includeParticipant, assessedByMe)).toList();
    }

    /**
     * GET /text-submission-without-assessment : get one textSubmission without assessment, to show whether there is still something to assess. The order in which submissions
     * should
     * be assessed is not considered.
     *
     * @param exerciseId      exerciseID for which a submission should be returned
     * @param correctionRound correctionRound for which submissions without a result should be returned
     * @return the ResponseEntity with status 200 (OK) and the textSubmission in body, which is empty when none is left
     */
    @FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
    @GetMapping("exercises/{exerciseId}/text-submission-without-assessment")
    @EnforceAtLeastTutorInExercise
    @NullableSuccessBody
    public ResponseEntity<TextSubmissionWithoutAssessmentDTO> getTextSubmissionWithoutAssessment(@PathVariable Long exerciseId,
            @RequestParam(value = "correction-round", defaultValue = "0") int correctionRound) {
        log.debug("REST request to get a text submission without assessment");
        TextExercise exercise = findExerciseWithNextSubmissionElseThrow(exerciseId, correctionRound);
        CourseAthenaConfigDTO athenaConfig = courseAthenaConfigRepository.findConfigForExercise(exercise);
        return textSubmissionService.getRandomTextSubmissionEligibleForNewAssessment(exercise, athenaConfig, true, exercise.isExamExercise(), correctionRound)
                .map(textSubmission -> nextSubmissionResponse(textSubmission, exercise, athenaConfig)).orElseGet(() -> ResponseEntity.ok(null));
    }

    /**
     * POST /text-submission-without-assessment/lock : select the textSubmission that should be assessed next and lock it for the current user.
     *
     * @param exerciseId      exerciseID for which a submission should be returned
     * @param correctionRound correctionRound for which submissions without a result should be returned
     * @return the ResponseEntity with status 200 (OK) and the locked textSubmission in body, which is empty when none is left
     */
    @FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
    @PostMapping("exercises/{exerciseId}/text-submission-without-assessment/lock")
    @EnforceAtLeastTutorInExercise
    @NullableSuccessBody
    public ResponseEntity<TextSubmissionWithoutAssessmentDTO> lockTextSubmissionWithoutAssessment(@PathVariable Long exerciseId,
            @RequestParam(value = "correction-round", defaultValue = "0") int correctionRound) {
        log.debug("REST request to lock a text submission without assessment");
        TextExercise exercise = findExerciseWithNextSubmissionElseThrow(exerciseId, correctionRound);
        // Before the selection: it asks Athena which submission to hand out next, and again for the response, where the
        // assessment editor gates the feedback suggestions on the same setting.
        CourseAthenaConfigDTO athenaConfig = courseAthenaConfigRepository.findConfigForExercise(exercise);
        return textSubmissionService.getRandomTextSubmissionEligibleForNewAssessment(exercise, athenaConfig, false, exercise.isExamExercise(), correctionRound)
                .map(selectedSubmission -> {
                    var textSubmission = textSubmissionService.lockTextSubmissionToBeAssessed(selectedSubmission.getId(), correctionRound);
                    textAssessmentService.prepareSubmissionForAssessment(textSubmission, textSubmission.getResultForCorrectionRound(correctionRound));
                    return nextSubmissionResponse(textSubmission, exercise, athenaConfig);
                }).orElseGet(() -> ResponseEntity.ok(null));
    }

    private TextExercise findExerciseWithNextSubmissionElseThrow(long exerciseId, int correctionRound) {
        if (!(exerciseRepository.findByIdElseThrow(exerciseId) instanceof TextExercise exercise)) {
            throw new BadRequestAlertException("The exerciseId does not belong to a text exercise", ENTITY_NAME, "wrongExerciseType");
        }
        // Check if tutors can start assessing the students submission
        textSubmissionService.checkIfExerciseDueDateIsReached(exercise);
        textSubmissionService.checkCorrectionRoundIsValidElseThrow(exercise, correctionRound);

        // Check if the limit of simultaneously locked submissions has been reached
        textSubmissionService.checkSubmissionLockLimit(exercise.getCourseViaExerciseGroupOrCourseMember().getId());
        return exercise;
    }

    private ResponseEntity<TextSubmissionWithoutAssessmentDTO> nextSubmissionResponse(TextSubmission textSubmission, TextExercise exercise, CourseAthenaConfigDTO athenaConfig) {
        exercise.setGradingCriteria(gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(exercise.getId()));

        // Make sure the exercise is connected to the participation in the json response
        final StudentParticipation studentParticipation = (StudentParticipation) textSubmission.getParticipation();
        studentParticipation.setExercise(exercise);

        // The client resolves the participation via submission.participation; it carries the exercise and the locked
        // submission with its results. Tutors must not see the student (double-blind); instructors may, matching the
        // previous hideDetails behavior which only stripped the participant for non-instructors.
        boolean includeStudent = authCheckService.isAtLeastInstructorForExercise(exercise, null);
        studentParticipation.setSubmissions(Set.of(textSubmission));
        TextParticipationDTO participationDTO = TextParticipationDTO.of(studentParticipation, includeStudent)
                .withExercise(TextExerciseResponseDTO.ofForAssessment(exercise, athenaConfig));
        return ResponseEntity.ok().body(TextSubmissionWithoutAssessmentDTO.of(textSubmission, participationDTO));
    }

    /**
     * Checks if a student has access to a submission.
     * This is the case if the due date is over and the student is the owner of the submission, or a student of the course whose
     * submission was compared with it in a plagiarism case they were notified about, like for programming exercises.
     * Throws an AccessForbiddenException otherwise.
     *
     * @param submissionId          the id of the submission to check
     * @param exerciseParticipation the participation of the submission
     */
    private void checkSubmissionAccessForStudent(long submissionId, ExerciseParticipationRowDTO exerciseParticipation) {
        ParticipationRowDTO participation = exerciseParticipation.participation();
        var exercise = exerciseDataRepository.findByIdElseThrow(exerciseParticipation.exerciseId());
        long participantId = participation.studentId() != null ? participation.studentId() : participation.teamId();
        BooleanSupplier afterDueDate = () -> exerciseDateService.isAfterDueDate(exercise, participation.id(), participation.testRun(), participation.individualDueDate(),
                participantId);
        User student = userRepository.getUser();
        if (!isOwnedBy(participation, findTeamMembers(participation), student.getLogin()) && !hasAccessToComparedSubmission(submissionId, exercise, student, afterDueDate)) {
            throw new AccessForbiddenException("The user is not the owner of the submission.");
        }

        if (!afterDueDate.getAsBoolean()) {
            throw new AccessForbiddenException("The submission period for this exercise is not over yet.");
        }
    }

    private List<UserNameDTO> findTeamMembers(ParticipationRowDTO participation) {
        return participation.teamId() == null ? List.of()
                : teamRepository.findMembersByTeamIds(List.of(participation.teamId())).stream()
                        .map(member -> UserNameDTO.of(member.userId(), member.login(), member.firstName(), member.lastName())).toList();
    }

    private static boolean isOwnedBy(ParticipationRowDTO participation, List<UserNameDTO> teamMembers, String login) {
        return participation.studentId() != null ? participation.studentLogin().equals(login) : teamMembers.stream().anyMatch(member -> member.login().equals(login));
    }

    private boolean hasAccessToComparedSubmission(long submissionId, ExerciseDataDTO exercise, User student, BooleanSupplier afterDueDate) {
        long exerciseId = exercise.fields().id();
        return authCheckService.isAtLeastStudentInCourse(exercise.courseOrExamCourse().id(), student)
                && plagiarismAccessApi.map(api -> api.hasAccessToComparedSubmission(exerciseId, submissionId, student.getLogin(), afterDueDate)).orElse(false)
                && isOwnSubmissionPeriodOver(exercise, student);
    }

    /**
     * Whether the submission period of the student is over, too. The checks above only look at the due date of the compared submission, but a student with an individual
     * due date may still be allowed to submit and must not see the text of another student before.
     *
     * @param exercise the exercise of the compared submission
     * @param student  the student who requests the compared submission
     * @return true if the student has a graded participation in the exercise and its due date has passed
     */
    private boolean isOwnSubmissionPeriodOver(ExerciseDataDTO exercise, User student) {
        var ownParticipations = studentParticipationRepository.findLatestSubmitTargetsByExerciseIdAndStudentId(exercise.fields().id(), student.getId(), Pageable.unpaged()).stream()
                .filter(ownParticipation -> !ownParticipation.testRun()).toList();
        return !ownParticipations.isEmpty() && ownParticipations.stream().allMatch(ownParticipation -> exerciseDateService.isAfterDueDate(exercise, ownParticipation.id(),
                ownParticipation.testRun(), ownParticipation.individualDueDate(), student.getId()));
    }

    /**
     * Checks if the student has been notified about a plagiarism case.
     * Throws an AccessForbiddenException if the student has not been notified.
     *
     * @param submissionId the id of the text submission to check
     * @param exerciseId   the id of the exercise of the submission
     */
    private void checkPotentialPlagiarismCaseForStudent(long submissionId, long exerciseId) {
        plagiarismAccessApi.ifPresent(api -> {
            if (!api.wasUserNotifiedByInstructor(exerciseId, submissionId, userRepository.getUser().getLogin())) {
                throw new AccessForbiddenException("The user has not yet been notified about a plagiarism case.");
            }
        });
    }
}
