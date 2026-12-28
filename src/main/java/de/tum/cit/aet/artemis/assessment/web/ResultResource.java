package de.tum.cit.aet.artemis.assessment.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.ExternalSubmissionExerciseRejection;
import de.tum.cit.aet.artemis.assessment.domain.ExternalSubmissionIneligibility;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.ExternalSubmissionCandidateDTO;
import de.tum.cit.aet.artemis.assessment.dto.ExternalSubmissionResultDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackAffectedStudentDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackAnalysisResponseDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackItemDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackPageableDTO;
import de.tum.cit.aet.artemis.assessment.dto.ResultDTO;
import de.tum.cit.aet.artemis.assessment.dto.ResultWithPointsPerGradingCriterionDTO;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.service.ExternalSubmissionEligibilityService;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.core.dto.SearchResultPageDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.allowedTools.AllowedTools;
import de.tum.cit.aet.artemis.core.security.allowedTools.ToolTokenType;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastEditorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.HeaderUtil;
import de.tum.cit.aet.artemis.core.web.util.PaginationUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.ParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.service.ParticipationAuthorizationCheckService;
import de.tum.cit.aet.artemis.exercise.service.ParticipationService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingFeedbackSynthesizerService;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for managing Result.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.RESULTS_AND_FEEDBACK_ANALYSIS)
@RestController
@RequestMapping("api/assessment/")
public class ResultResource {

    private static final Logger log = LoggerFactory.getLogger(ResultResource.class);

    private static final String ENTITY_NAME = "result";

    @Value("${jhipster.clientApp.name}")
    private String applicationName;

    private final ResultRepository resultRepository;

    private final ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService;

    private final ParticipationService participationService;

    private final ResultService resultService;

    private final ExternalSubmissionEligibilityService externalSubmissionEligibilityService;

    private final ExerciseRepository exerciseRepository;

    private final AuthorizationCheckService authCheckService;

    private final ParticipationAuthorizationCheckService participationAuthCheckService;

    private final UserRepository userRepository;

    private final ParticipationRepository participationRepository;

    private final StudentParticipationRepository studentParticipationRepository;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    public ResultResource(ResultRepository resultRepository, ParticipationService participationService, ResultService resultService,
            ExternalSubmissionEligibilityService externalSubmissionEligibilityService, ExerciseRepository exerciseRepository, AuthorizationCheckService authCheckService,
            ParticipationAuthorizationCheckService participationAuthCheckService, UserRepository userRepository, ParticipationRepository participationRepository,
            StudentParticipationRepository studentParticipationRepository, ProgrammingExerciseRepository programmingExerciseRepository,
            ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService) {
        this.resultRepository = resultRepository;
        this.participationService = participationService;
        this.resultService = resultService;
        this.externalSubmissionEligibilityService = externalSubmissionEligibilityService;
        this.exerciseRepository = exerciseRepository;
        this.authCheckService = authCheckService;
        this.participationAuthCheckService = participationAuthCheckService;
        this.userRepository = userRepository;
        this.participationRepository = participationRepository;
        this.studentParticipationRepository = studentParticipationRepository;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.programmingFeedbackSynthesizerService = programmingFeedbackSynthesizerService;
    }

    /**
     * GET /exercises/:exerciseId/results-with-points-per-criterion : get the successful results for an exercise, ordered ascending by build completion date.
     * Also contains for each result the points the student achieved with manual feedback. Those points are grouped as sum for each grading criterion.
     *
     * @param exerciseId      of the exercise for which to retrieve the results.
     * @param withSubmissions defines if submissions are loaded from the database for the results.
     * @return the ResponseEntity with status 200 (OK) and the list of results with points in body.
     */
    @FeatureUsage(UserFeature.EXERCISE_SCORES)
    @GetMapping("exercises/{exerciseId}/results-with-points-per-criterion")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<List<ResultWithPointsPerGradingCriterionDTO>> getResultsForExerciseWithPointsPerCriterion(@PathVariable Long exerciseId,
            @RequestParam(defaultValue = "true") boolean withSubmissions) {
        final Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);

        final Set<StudentParticipation> participations = studentParticipationRepository.findByExerciseIdAndTestRunWithEagerSubmissionsResultsAndParticipant(exerciseId, false);

        final Course course = exercise.getCourseViaExerciseGroupOrCourseMember();
        final List<Result> results = resultService.resultsForExercise(participations, withSubmissions);
        final Map<Long, List<FeedbackItemDTO>> feedbackByResultId = programmingFeedbackSynthesizerService.loadFeedbackItems(results);
        final List<ResultWithPointsPerGradingCriterionDTO> resultsWithPoints = results.stream()
                .map(result -> resultService.calculatePointsPerGradingCriterion(result, feedbackByResultId.get(result.getId()), course)).toList();

        return ResponseEntity.ok().body(resultsWithPoints);
    }

    /**
     * GET /participations/:participationId/results/:resultId/details : get the build result details from CI service for the "id" result.
     * This method is only invoked if the result actually includes details (e.g. feedback or build errors)
     *
     * @param participationId the id of the participation to the result
     * @param resultId        the id of the result to retrieve. If the participation related to the result is not a StudentParticipation or ProgrammingExerciseParticipation, the
     *                            endpoint will return forbidden!
     * @return the ResponseEntity with status 200 (OK) and with body the feedback of the result, status 404 (Not Found) if the result does not exist or 403 (forbidden) if the
     *         user does not have permissions to access the participation.
     */
    @FeatureUsage(UserFeature.EXERCISE_FEEDBACK)
    @GetMapping("participations/{participationId}/results/{resultId}/details")
    @EnforceAtLeastStudent
    @AllowedTools(ToolTokenType.SCORPIO)
    public ResponseEntity<List<FeedbackDTO>> getResultDetails(@PathVariable Long participationId, @PathVariable Long resultId) {
        log.debug("REST request to get details of Result : {}", resultId);
        Result result = resultRepository.findByIdWithEagerFeedbacksElseThrow(resultId);
        Participation participation = result.getSubmission().getParticipation();
        if (!participation.getId().equals(participationId)) {
            throw new BadRequestAlertException("participationId of the path does not match the participationId of the participation corresponding to the result " + resultId + " !",
                    "participationId", "400");
        }

        participationAuthCheckService.checkCanAccessParticipationElseThrow(participation);

        // results of an exam exercise are only served to the student once they may see them
        if (participation instanceof StudentParticipation studentParticipation && !authCheckService.isAtLeastTeachingAssistantForExercise(studentParticipation.getExercise())
                && participationAuthCheckService.shouldHideExamExerciseResults(studentParticipation)) {
            throw new AccessForbiddenException("The results of this exam exercise are not available yet.");
        }

        return new ResponseEntity<>(resultService.loadFeedbackForClient(result).stream().map(FeedbackDTO::of).toList(), HttpStatus.OK);
    }

    /**
     * GET /participations/:participationId/results/build-job-ids : Get the build job ids for the results of a programming exercise participation if the respective build logs are
     * available (else null)
     *
     * @param participationId the id of the participation to the results
     * @return the ResponseEntity with status 200 (OK) and with body the map of resultId and build job id, status 404 (Not Found) if the participation does not exist or 403
     *         (forbidden) if the user does not have permissions to access the participation.
     */
    @FeatureUsage(UserFeature.PROGRAMMING_RESULTS)
    @GetMapping("participations/{participationId}/results/build-job-ids")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Map<Long, String>> getBuildJobIdsForResultsOfParticipation(@PathVariable long participationId) {
        log.debug("REST request to get build job ids for results of participation : {}", participationId);
        var participation = participationRepository.findByIdElseThrow(participationId);
        checkCanAccessParticipationElseThrow(participation);
        Map<Long, String> resultBuildJobMap = resultService.getLogsAvailabilityForResults(participationId);
        return new ResponseEntity<>(resultBuildJobMap, HttpStatus.OK);
    }

    /**
     * Verifies that the currently authenticated user is allowed to access the given participation.
     * <p>
     * For {@link StudentParticipation} instances, this requires that the user has at least the {@link Role#TEACHING_ASSISTANT} role for the participation's exercise.
     * For {@link ProgrammingExerciseParticipation} instances, the corresponding {@link ProgrammingExercise} is first resolved from the database and the same role check is applied.
     * </p>
     * <p>
     * If the programming exercise for a {@link ProgrammingExerciseParticipation} cannot be found,
     * an {@link EntityNotFoundException} is thrown. If the user does not have sufficient permissions, will throw an appropriate access exception.
     * </p>
     *
     * @param participation the participation for which access permissions should be validated; must be a {@link StudentParticipation} or {@link ProgrammingExerciseParticipation}
     * @throws EntityNotFoundException  if a programming participation has no associated programming exercise
     * @throws AccessForbiddenException if the user does not have the required role
     */
    private void checkCanAccessParticipationElseThrow(Participation participation) {
        if (participation instanceof StudentParticipation studentParticipation) {
            authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.TEACHING_ASSISTANT, studentParticipation.getExercise(), null);
        }
        else if (participation instanceof ProgrammingExerciseParticipation programmingExerciseParticipation) {
            final ProgrammingExercise programmingExercise = programmingExerciseRepository.getProgrammingExerciseFromParticipation(programmingExerciseParticipation);
            if (programmingExercise == null) {
                log.error("canAccessParticipation: could not find programming exercise of participation id {}", participation.getId());
                // Cannot access a programming participation that has no programming exercise associated with it
                throw new EntityNotFoundException("ProgrammingExercise from participation", participation.getId());
            }
            authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.TEACHING_ASSISTANT, programmingExercise, null);
        }
        else {
            throw new BadRequestAlertException("Participation with id " + participation.getId() + " is not a StudentParticipation or ProgrammingExerciseParticipation!",
                    "Participation", "participation.type.not.known");
        }
    }

    /**
     * POST exercises/:exerciseId/external-submission-results : Creates a new result for the provided exercise and student (a participation and an empty submission will also be
     * created if they do not exist yet)
     *
     * @param exerciseId   The exercise ID for which a result should get created
     * @param studentLogin The student login (username) for which a result should get created
     * @param resultDTO    The score, rated flag and feedback of the result to be created
     * @return The newly created result
     * @throws URISyntaxException if the Location URI syntax is incorrect
     */
    @FeatureUsage(UserFeature.EXERCISE_SCORES)
    @PostMapping("exercises/{exerciseId}/external-submission-results")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<ResultDTO> createResultForExternalSubmission(@PathVariable Long exerciseId, @RequestParam String studentLogin,
            @RequestBody ExternalSubmissionResultDTO resultDTO) throws URISyntaxException {
        log.debug("REST request to create Result for External Submission for Exercise : {}", exerciseId);
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);

        Optional<ExternalSubmissionExerciseRejection> exerciseRejection = externalSubmissionEligibilityService.checkExerciseAcceptsExternalSubmissions(exercise);
        if (exerciseRejection.isPresent()) {
            return ResponseEntity.badRequest()
                    .headers(HeaderUtil.createFailureAlert(applicationName, true, ENTITY_NAME, exerciseRejection.get().getErrorKey(), exerciseRejection.get().getDefaultMessage()))
                    .build();
        }

        // The same rules decide which students the dialog suggests, see searchExternalSubmissionCandidates
        Optional<User> student = userRepository.findOneWithAuthoritiesByLogin(studentLogin);
        Optional<ExternalSubmissionIneligibility> ineligibility = student.isEmpty() ? Optional.of(ExternalSubmissionIneligibility.NOT_IN_COURSE)
                : externalSubmissionEligibilityService.checkEligibility(exercise, student.get());
        if (ineligibility.isPresent()) {
            return ResponseEntity.badRequest()
                    .headers(HeaderUtil.createFailureAlert(applicationName, true, ENTITY_NAME, ineligibility.get().getErrorKey(), ineligibility.get().getDefaultMessage())).build();
        }

        // checked on the raw value before the conversion rounds it (which fails on a non-finite score) and before the participation and the
        // empty submission are created; an unrated external result may have no score at all
        if (resultDTO.score() != null) {
            exercise.checkScoreWithinBoundsElseThrow(resultDTO.score());
        }
        Result result = resultDTO.toEntity();
        resultService.validateGradingInstructions(result.getFeedbacks(), exercise.getId());

        // Create a participation and a submitted empty submission if they do not exist yet
        StudentParticipation participation = participationService.createParticipationWithEmptySubmissionIfNotExisting(exercise, student.get(), SubmissionType.EXTERNAL);
        Submission submission = participationRepository.findByIdWithSubmissionsElseThrow(participation.getId()).findLatestSubmission().orElseThrow();
        result.setSubmission(submission);
        // the check above guarantees that the submission holds no result yet, so this is the result of the first correction round
        result.setCorrectionRound(0);
        // the exercise id is a non-null column on the result; it is derived from the path, never from the request
        result.setExerciseId(exercise.getId());

        // Create a new manual result which can be rated or unrated depending on what was specified in the create form
        Result savedResult = resultService.createNewManualResult(result, result.isRated());

        return ResponseEntity.created(new URI("/api/results/" + savedResult.getId()))
                .headers(HeaderUtil.createEntityCreationAlert(applicationName, true, ENTITY_NAME, savedResult.getId().toString())).body(ResultDTO.of(savedResult));
    }

    /**
     * GET exercises/:exerciseId/external-submission-candidates : Searches the students of the exercise's course for the external submission dialog and reports for each
     * whether they can receive an external submission result. The checks run in a fixed order: the role check of the annotation, then whether the exercise takes
     * external submissions at all, then the length of the search term.
     *
     * @param exerciseId the id of the exercise
     * @param searchTerm part of the login, name, email or registration number, at least {@link ExternalSubmissionEligibilityService#MIN_SEARCH_TERM_LENGTH} characters
     * @param page       zero-based page index
     * @param pageSize   number of students per page
     * @return the matching students sorted by name, with pagination headers
     */
    @FeatureUsage(UserFeature.EXERCISE_SCORES)
    @ApiResponse(responseCode = "200", headers = {
            @Header(name = "X-Total-Count", description = "The total number of elements over all pages", schema = @Schema(type = "integer", format = "int64")) })
    @GetMapping("exercises/{exerciseId}/external-submission-candidates")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<List<ExternalSubmissionCandidateDTO>> searchExternalSubmissionCandidates(@PathVariable long exerciseId, @RequestParam String searchTerm,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page, @RequestParam(defaultValue = "10") @Min(1) @Max(50) int pageSize) {
        log.debug("REST request to search external submission candidates for exercise {}", exerciseId);
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);

        Optional<ExternalSubmissionExerciseRejection> exerciseRejection = externalSubmissionEligibilityService.checkExerciseAcceptsExternalSubmissions(exercise);
        if (exerciseRejection.isPresent()) {
            return ResponseEntity.badRequest()
                    .headers(HeaderUtil.createFailureAlert(applicationName, true, ENTITY_NAME, exerciseRejection.get().getErrorKey(), exerciseRejection.get().getDefaultMessage()))
                    .build();
        }
        if (searchTerm.strip().length() < ExternalSubmissionEligibilityService.MIN_SEARCH_TERM_LENGTH) {
            return ResponseEntity.badRequest().headers(HeaderUtil.createFailureAlert(applicationName, true, ENTITY_NAME, "searchTermTooShort",
                    "The search term must have at least " + ExternalSubmissionEligibilityService.MIN_SEARCH_TERM_LENGTH + " characters.")).build();
        }

        Page<ExternalSubmissionCandidateDTO> candidates = externalSubmissionEligibilityService.searchCandidates(exercise, searchTerm.strip(), page, pageSize);
        HttpHeaders headers = PaginationUtil.generatePaginationHttpHeaders(ServletUriComponentsBuilder.fromCurrentRequest(), candidates);
        return new ResponseEntity<>(candidates.getContent(), headers, HttpStatus.OK);
    }

    /**
     * GET /exercises/{exerciseId}/feedback-details : Retrieves paginated and filtered aggregated feedback details for a specified exercise.
     * <br>
     * This endpoint provides detailed feedback analytics, including:
     * - The count and relative count (percentage) of each unique feedback entry.
     * - Associated test case names.
     * - Task names, mapped from test cases.
     * <br>
     * Pagination, sorting, and filtering options allow flexible data retrieval:
     * <ul>
     * <li><b>Pagination:</b> Based on page number and page size, as specified in the request.</li>
     * <li><b>Sorting:</b> By column (e.g., "count" or "detailTexts") and sorting order (ASCENDING or DESCENDING).
     * If the specified column is not valid for sorting, the default sorting column is "count".</li>
     * <li><b>Filtering:</b>
     * <ul>
     * <li><b>Task names:</b> Filters feedback entries by specific task names, including "Not assigned to task" if unassigned feedback is requested.</li>
     * <li><b>Test case names:</b> Filters feedback by specified test cases, using only active test cases from the exercise.</li>
     * <li><b>Occurrence range:</b> Filters by the minimum and maximum number of occurrences (inclusive).</li>
     * <li><b>Search term:</b> Case-insensitive filter applied to feedback detail text.</li>
     * <li><b>Error categories:</b> Filters feedback entries by specified error categories (e.g., "Student Error," "Ares Error," and "AST Error").</li>
     * </ul>
     * </li>
     * </ul>
     *
     * @param exerciseId    The unique identifier of the exercise for which feedback details are requested.
     * @param groupFeedback Should the feedback be grouped
     * @param data          A {@link FeedbackPageableDTO} object containing pagination, sorting, and filtering parameters, including:
     *                          <ul>
     *                          <li>Page number and page size</li>
     *                          <li>Search term (optional)</li>
     *                          <li>Sorting order (ASCENDING or DESCENDING)</li>
     *                          <li>Sorted column</li>
     *                          <li>Filter task names (optional)</li>
     *                          <li>Filter test case names (optional)</li>
     *                          <li>Occurrence range (optional)</li>
     *                          <li>Error categories (optional)</li>
     *                          </ul>
     * @return A {@link ResponseEntity} containing a {@link FeedbackAnalysisResponseDTO}, which includes:
     *         <ul>
     *         <li>{@link SearchResultPageDTO < FeedbackDetailDTO >} feedbackDetails: Paginated and filtered feedback details for the exercise.</li>
     *         <li>long totalItems: The total count of feedback entries (for pagination).</li>
     *         <li>Set<String> taskNames: A set of task names relevant to the feedback items, including "Not assigned to task" if applicable.</li>
     *         <li>List<String> testCaseNames: A list of active test case names used in the feedback.</li>
     *         <li>List<String> errorCategories: The list of error categories included in the feedback details, such as "Student Error," "Ares Error," and "AST Error".</li>
     *         </ul>
     */
    @GetMapping("exercises/{exerciseId}/feedback-details")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<FeedbackAnalysisResponseDTO> getFeedbackDetailsPaged(@PathVariable long exerciseId, @RequestParam("groupFeedback") boolean groupFeedback,
            @ParameterObject @ModelAttribute FeedbackPageableDTO data) {
        FeedbackAnalysisResponseDTO response = resultService.getFeedbackDetailsOnPage(exerciseId, data, groupFeedback);
        return ResponseEntity.ok(response);
    }

    /**
     * GET /exercises/{exerciseId}/feedback-details-max-count : Retrieves the maximum number of feedback occurrences for a given exercise.
     * This method is useful for determining the highest count of feedback occurrences across all feedback items for the exercise,
     * which can then be used to filter or adjust feedback analysis results.
     *
     * @param exerciseId The ID of the exercise for which the maximum feedback count should be retrieved.
     * @return A {@link ResponseEntity} containing the maximum count of feedback occurrences (long).
     */
    @GetMapping("exercises/{exerciseId}/feedback-details-max-count")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<Long> getMaxCount(@PathVariable long exerciseId) {
        long maxCount = resultService.getMaxCountForExercise(exerciseId);
        return ResponseEntity.ok(maxCount);
    }

    /**
     * GET /exercises/{exerciseId}/feedback-details-participation : Retrieves paginated details of students affected by specific feedback entries for a specified exercise.
     * This endpoint returns details of students whose submissions were impacted by specified feedback entries, including student information
     * and participation details.
     * <br>
     *
     * @param exerciseId  for which the participation data is requested.
     * @param feedbackId1 Optional first detail text id to filter affected students by specific feedback entries.
     * @param feedbackId2 Optional second detail text id to filter affected students by specific feedback entries.
     * @param feedbackId3 Optional third detail text id to filter affected students by specific feedback entries.
     * @param feedbackId4 Optional fourth detail text id to filter affected students by specific feedback entries.
     * @param feedbackId5 Optional fifth detail text id to filter affected students by specific feedback entries.
     * @return A {@link ResponseEntity} containing a {@link List} of {@link FeedbackAffectedStudentDTO}, each representing a student affected by the feedback entries.
     */
    @GetMapping("exercises/{exerciseId}/feedback-details-participation")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<List<FeedbackAffectedStudentDTO>> getAffectedStudentsWithFeedback(@PathVariable long exerciseId,
            @RequestParam(value = "feedbackId1", required = false) Long feedbackId1, @RequestParam(value = "feedbackId2", required = false) Long feedbackId2,
            @RequestParam(value = "feedbackId3", required = false) Long feedbackId3, @RequestParam(value = "feedbackId4", required = false) Long feedbackId4,
            @RequestParam(value = "feedbackId5", required = false) Long feedbackId5) {
        List<Long> feedbackIds = Stream.of(feedbackId1, feedbackId2, feedbackId3, feedbackId4, feedbackId5).filter(Objects::nonNull).toList();

        List<FeedbackAffectedStudentDTO> participation = resultService.getAffectedStudentsWithFeedbackIds(exerciseId, feedbackIds);
        return ResponseEntity.ok(participation);
    }
}
