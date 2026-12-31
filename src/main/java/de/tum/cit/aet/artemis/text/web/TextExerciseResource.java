package de.tum.cit.aet.artemis.text.web;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.assessment.repository.ExampleParticipationRepository;
import de.tum.cit.aet.artemis.assessment.repository.GradingCriterionRepository;
import de.tum.cit.aet.artemis.assessment.repository.TextBlockRepository;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.core.dto.SearchResultPageDTO;
import de.tum.cit.aet.artemis.core.dto.pageablesearch.SearchTermPageableSearchDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.security.allowedScopes.AgentScope;
import de.tum.cit.aet.artemis.core.security.allowedScopes.AllowedScopes;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastTutorInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastEditorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastTutorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.exam.api.ExamAccessApi;
import de.tum.cit.aet.artemis.exam.config.ExamApiNotPresentException;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseContextDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDataDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.dto.ResultWithFeedbackDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionResultRowDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseDataRepository;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamAssignmentConfigRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDeletionService;
import de.tum.cit.aet.artemis.exercise.service.ExerciseService;
import de.tum.cit.aet.artemis.exercise.service.SubmissionViewService;
import de.tum.cit.aet.artemis.text.config.TextEnabled;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.dto.ExampleSubmissionDTO;
import de.tum.cit.aet.artemis.text.dto.TextBlockDTO;
import de.tum.cit.aet.artemis.text.dto.TextExerciseListItemDTO;
import de.tum.cit.aet.artemis.text.dto.TextExerciseResponseDTO;
import de.tum.cit.aet.artemis.text.dto.TextParticipationDTO;
import de.tum.cit.aet.artemis.text.dto.TextSubmissionAssessmentDTO;
import de.tum.cit.aet.artemis.text.repository.TextExerciseRepository;
import de.tum.cit.aet.artemis.text.service.TextExerciseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for managing TextExercise.
 */
@Conditional(TextEnabled.class)
@Lazy
@FeatureUsage(UserFeature.TEXT_AUTHORING)
@RestController
@RequestMapping("api/text/")
public class TextExerciseResource {

    private static final Logger log = LoggerFactory.getLogger(TextExerciseResource.class);

    private static final String ENTITY_NAME = "textExercise";

    private final TextExerciseService textExerciseService;

    private final ExerciseService exerciseService;

    private final ExerciseDeletionService exerciseDeletionService;

    private final AuthorizationCheckService authCheckService;

    private final Optional<ExamAccessApi> examAccessApi;

    private final TextBlockRepository textBlockRepository;

    private final TextExerciseRepository textExerciseRepository;

    private final TeamAssignmentConfigRepository teamAssignmentConfigRepository;

    private final PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository;

    private final UserRepository userRepository;

    private final ExampleParticipationRepository exampleParticipationRepository;

    private final GradingCriterionRepository gradingCriterionRepository;

    private final ChannelRepository channelRepository;

    private final SubmissionViewService submissionViewService;

    private final SubmissionRepository submissionRepository;

    private final ExerciseDataRepository exerciseDataRepository;

    public TextExerciseResource(TextExerciseRepository textExerciseRepository, TextExerciseService textExerciseService, ExerciseDeletionService exerciseDeletionService,
            UserRepository userRepository, AuthorizationCheckService authCheckService, ExampleParticipationRepository exampleParticipationRepository,
            ExerciseService exerciseService, GradingCriterionRepository gradingCriterionRepository, TextBlockRepository textBlockRepository, ChannelRepository channelRepository,
            Optional<ExamAccessApi> examAccessApi, TeamAssignmentConfigRepository teamAssignmentConfigRepository,
            PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository, SubmissionViewService submissionViewService, SubmissionRepository submissionRepository,
            ExerciseDataRepository exerciseDataRepository) {
        this.exerciseDataRepository = exerciseDataRepository;
        this.teamAssignmentConfigRepository = teamAssignmentConfigRepository;
        this.plagiarismDetectionConfigRepository = plagiarismDetectionConfigRepository;
        this.exerciseDeletionService = exerciseDeletionService;
        this.textBlockRepository = textBlockRepository;
        this.textExerciseService = textExerciseService;
        this.textExerciseRepository = textExerciseRepository;
        this.userRepository = userRepository;
        this.authCheckService = authCheckService;
        this.exampleParticipationRepository = exampleParticipationRepository;
        this.exerciseService = exerciseService;
        this.gradingCriterionRepository = gradingCriterionRepository;
        this.channelRepository = channelRepository;
        this.examAccessApi = examAccessApi;
        this.submissionViewService = submissionViewService;
        this.submissionRepository = submissionRepository;
    }

    /**
     * GET /courses/:courseId/exercises : get all the exercises.
     *
     * @param courseId id of the course of which all the exercises should be fetched
     * @return the ResponseEntity with status 200 (OK) and the list of textExercises in body
     */
    @GetMapping("courses/{courseId}/text-exercises")
    @EnforceAtLeastTutorInCourse
    @AllowedScopes(AgentScope.EXERCISES_DRAFT)
    @Operation(summary = "List the text exercises of a course", description = "Returns a summary of every text exercise of the course, with its id, title, dates and points. Get one exercise for all its fields.")
    public ResponseEntity<List<TextExerciseListItemDTO>> getTextExercisesForCourse(@PathVariable Long courseId) {
        log.debug("REST request to get all text exercises for course {}", courseId);
        return ResponseEntity.ok(textExerciseService.getCourseExerciseList(courseId));
    }

    /**
     * GET /text-exercises/:id : get the "id" textExercise.
     *
     * @param exerciseId                    the id of the textExercise to retrieve
     * @param withPlagiarismDetectionConfig boolean flag whether to include the plagiarism detection config of the exercise
     * @return the ResponseEntity with status 200 (OK) and with body the textExercise, or with
     *         status 404 (Not Found)
     */
    @GetMapping("text-exercises/{exerciseId}")
    @EnforceAtLeastTutorInExercise
    @AllowedScopes(AgentScope.EXERCISES_DRAFT)
    @Operation(summary = "Get a text exercise", description = "Returns all fields of a text exercise. Exercises of exams cannot be read with an agent token.")
    public ResponseEntity<TextExerciseResponseDTO> getTextExercise(@PathVariable Long exerciseId, @RequestParam(defaultValue = "false") boolean withPlagiarismDetectionConfig) {
        return loadTextExerciseDetails(exerciseId, withPlagiarismDetectionConfig, false);
    }

    /**
     * Retrieves management details of an exam text exercise.
     *
     * @param exerciseId                    the id of the exam exercise to retrieve
     * @param withPlagiarismDetectionConfig whether to include the plagiarism detection configuration
     * @return the full management details of the exam exercise
     */
    @GetMapping("text-exercises/{exerciseId}/for-exam")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<TextExerciseResponseDTO> getTextExerciseForExam(@PathVariable Long exerciseId,
            @RequestParam(defaultValue = "false") boolean withPlagiarismDetectionConfig) {
        return loadTextExerciseDetails(exerciseId, withPlagiarismDetectionConfig, true);
    }

    private ResponseEntity<TextExerciseResponseDTO> loadTextExerciseDetails(Long exerciseId, boolean withPlagiarismDetectionConfig, boolean forExam) {
        log.debug("REST request to get TextExercise : {}", exerciseId);
        ExerciseDataDTO textExercise = exerciseDataRepository.findByIdElseThrow(exerciseId, TextExercise.class);
        if (forExam ? !textExercise.isExamExercise() : !textExercise.isCourseExercise()) {
            throw new AccessForbiddenException("The exercise does not belong to the requested course or exam context");
        }
        // The response reports these settings, which an exercise does not carry by itself.
        var settings = new ExerciseSettingsDTO(teamAssignmentConfigRepository.loadFor(exerciseId, textExercise.fields().mode()),
                withPlagiarismDetectionConfig ? plagiarismDetectionConfigRepository.loadFor(exerciseId) : null,
                textExercise.isCourseExercise() ? channelRepository.findChannelNameByExerciseId(exerciseId) : null);

        Set<ExampleSubmissionDTO> exampleSubmissions = exampleParticipationRepository.findAllWithResultByExerciseId(exerciseId).stream().map(ExampleSubmissionDTO::of)
                .collect(Collectors.toSet());
        Set<GradingCriterion> gradingCriteria = gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(exerciseId);

        return ResponseEntity.ok().body(TextExerciseResponseDTO.ofForManagement(textExercise, settings, GradingCriterionDTO.ofAll(gradingCriteria),
                exerciseDataRepository.findCompetencyLinksById(exerciseId), exampleSubmissions, exerciseService.isGradingInstructionFeedbackUsed(gradingCriteria)));
    }

    /**
     * DELETE /text-exercises/:exerciseId : delete the "exerciseId" textExercise in the background. The progress is sent over the websocket topic of the exercise.
     *
     * @param exerciseId the id of the textExercise to delete
     * @return the ResponseEntity with status 202 (Accepted), or 409 (Conflict) if the exercise is already being deleted
     */
    @DeleteMapping("text-exercises/{exerciseId}")
    @EnforceAtLeastInstructorInExercise
    @ApiResponse(responseCode = "202", description = "The deletion of the text exercise has started.")
    public ResponseEntity<Void> deleteTextExercise(@PathVariable Long exerciseId) {
        log.info("REST request to delete TextExercise : {}", exerciseId);
        var textExercise = textExerciseRepository.findByIdElseThrow(exerciseId);
        var user = userRepository.getUserWithAuthorities();
        var course = textExercise.getCourseViaExerciseGroupOrCourseMemberElseThrow();

        // NOTE: we use the exerciseDeletionService here, because this one makes sure to clean up all lazy references correctly.
        // Audit only once the deletion is accepted, so a refused duplicate request is not audited.
        exerciseDeletionService.startAsyncDeletion(textExercise, false, () -> {
            exerciseService.logDeletion(textExercise, course, user);
        });
        return ResponseEntity.accepted().build();
    }

    /**
     * Returns the data needed for the text editor, which includes the participation, textSubmission
     * with answer if existing and the assessments if the submission was already submitted.
     *
     * @param participationId the participationId for which to find the data for the text editor
     * @param resultId        optional id of a specific result to retrieve; if not provided, returns the latest assessment and Athena request history
     * @return the ResponseEntity with the participation as body
     */
    // TODO: fix the URL scheme
    @FeatureUsage(UserFeature.TEXT_EXERCISES)
    @GetMapping({ "participations/{participationId}/text-editor", "text-editor/{participationId}" })
    @EnforceAtLeastStudent
    public ResponseEntity<TextParticipationDTO> getDataForTextEditor(@PathVariable Long participationId, @RequestParam(value = "resultId", required = false) Long resultId) {
        return getDataForTextEditor(participationId, resultId, false);
    }

    /**
     * Returns the text editor payload for staff in the participation's exercise.
     *
     * @param participationId the participation to view
     * @param resultId        optional result selection
     * @return the staff editor projection
     */
    @FeatureUsage(UserFeature.TEXT_EXERCISES)
    @GetMapping("participations/{participationId}/text-editor/for-staff")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<TextParticipationDTO> getDataForTextEditorForStaff(@PathVariable Long participationId,
            @RequestParam(value = "resultId", required = false) Long resultId) {
        return getDataForTextEditor(participationId, resultId, true);
    }

    private ResponseEntity<TextParticipationDTO> getDataForTextEditor(Long participationId, Long resultId, boolean staffView) {
        var context = submissionViewService.findContextElseThrow(participationId, staffView);
        ExerciseContextDTO exercise = context.exercise();
        if (exercise.exerciseType() != ExerciseType.TEXT) {
            throw new BadRequestAlertException("The exercise of the participation is not a text exercise.", ENTITY_NAME, "wrongExerciseType");
        }

        String login = SecurityUtils.getCurrentUserLogin().orElseThrow();
        boolean isOwner = context.isOwnedBy(login);
        if (!staffView && !isOwner) {
            throw new AccessForbiddenException();
        }

        if (exercise.isExamExercise()) {
            ExamAccessApi api = examAccessApi.orElseThrow(() -> new ExamApiNotPresentException(ExamAccessApi.class));
            if (staffView) {
                api.checkIfAllowedToGetExamResult(context, login);
            }
            else {
                api.checkIfOwnerAllowedToGetExamResult(context);
            }
        }

        boolean assessmentPeriodOver = ExerciseDateService.isAfterAssessmentDueDate(exercise);
        var submissions = submissionViewService.withResults(submissionRepository.findRowsByParticipationId(participationId)).stream().map(submission -> {
            var visibleResults = staffView ? submission.results() : selectResultsForOwner(submission.results(), assessmentPeriodOver);
            return submission.withResults(selectEditorResults(visibleResults, resultId));
        }).toList();
        if (resultId != null && submissions.stream().allMatch(submission -> submission.results().isEmpty())) {
            throw new EntityNotFoundException("Result", resultId);
        }

        var visibleContext = context.withExercise(exercise.withoutSensitiveInformation().withoutExamCourse());
        var participationDTO = visibleContext.toParticipationDTO();
        List<TextSubmissionAssessmentDTO> submissionDTOs = submissions.stream().map(submission -> {
            // The text blocks are needed to display the feedback in the client.
            List<TextBlockDTO> blocks = submission.results().isEmpty() ? null
                    : textBlockRepository.findAllBySubmissionId(submission.submission().id()).stream().map(TextBlockDTO::of).toList();
            return TextSubmissionAssessmentDTO.of(submission, participationDTO, blocks);
        }).toList();
        if (submissionDTOs.isEmpty()) {
            // the client relies on the existence of at least one submission
            submissionDTOs = List.of(TextSubmissionAssessmentDTO.empty());
        }

        boolean includeStudent = isOwner || authCheckService.isAtLeastInstructorInExercise(exercise.id());
        return ResponseEntity.ok(TextParticipationDTO.ofForEditor(visibleContext, includeStudent, submissionDTOs));
    }

    /**
     * Leaves out what the owner of a submission may not see: assessments before the assessment due date, drafts of assessments at any time, and the internal details of every
     * result. Athena requests remain, because we want to have the preliminary feedback before the assessment due date too, but unfinished and failed ones have no feedback.
     * A finished assessment has no assessor anymore once the account of the assessor is deleted, so only its completion date counts.
     *
     * @param results              the results of the submission, ordered by id
     * @param assessmentPeriodOver whether the assessment due date is over
     * @return the results for the owner in the same order
     */
    private static List<ResultWithFeedbackDTO> selectResultsForOwner(List<ResultWithFeedbackDTO> results, boolean assessmentPeriodOver) {
        return results.stream().filter(result -> result.result().isAthenaBased() || assessmentPeriodOver && result.result().completionDate() != null)
                .map(ResultWithFeedbackDTO::withoutSensitiveInformation)
                .map(result -> result.result().isAthenaBased() && !Boolean.TRUE.equals(result.result().successful()) ? result.withoutFeedback() : result).toList();
    }

    /**
     * Selects the results of a submission that the text editor shows. Athena requests remain in the response for pending-request guards and quota calculations, but an
     * unfinished or failed request must not displace the latest assessment.
     *
     * @param visibleResults the results that the viewer may see, ordered by id
     * @param resultId       the id of the requested result, or null for the latest assessment and all Athena requests
     * @return the results to show
     */
    private static List<ResultWithFeedbackDTO> selectEditorResults(List<ResultWithFeedbackDTO> visibleResults, @Nullable Long resultId) {
        if (resultId != null) {
            return visibleResults.stream().filter(result -> result.result().id() == resultId).toList();
        }
        var resultsToReturn = new LinkedHashSet<>(visibleResults.stream().filter(result -> result.result().isAthenaBased()).toList());
        visibleResults.stream().filter(result -> isGradeRelevant(result.result())).reduce((_, latest) -> latest).ifPresent(resultsToReturn::add);
        return List.copyOf(resultsToReturn);
    }

    private static boolean isGradeRelevant(SubmissionResultRowDTO result) {
        if (result.isAthenaBased()) {
            return Boolean.TRUE.equals(result.successful());
        }
        return result.assessmentType() != AssessmentType.AUTOMATIC || result.completionDate() != null;
    }

    /**
     * Search for all text exercises by id, title and course title. The result is pageable since there
     * might be hundreds of exercises in the DB.
     *
     * @param search         The pageable search containing the page size, page number and query string
     * @param isCourseFilter Whether to search in the courses for exercises
     * @param isExamFilter   Whether to search in the groups for exercises
     * @return The desired page, sorted and matching the given query
     */
    // The generic sort column of the search object is not documented by springdoc on its own.
    @Parameter(name = "sortedColumn", in = ParameterIn.QUERY, required = true, schema = @Schema(type = "string"))
    @GetMapping("text-exercises")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<SearchResultPageDTO<TextExerciseListItemDTO>> getTextExercisesOnPage(@ParameterObject SearchTermPageableSearchDTO<String> search,
            @RequestParam(defaultValue = "true") boolean isCourseFilter, @RequestParam(defaultValue = "true") boolean isExamFilter) {
        final var user = userRepository.getUserWithAuthorities();
        SearchResultPageDTO<ExerciseDataDTO> page = textExerciseService.getAllOnPageWithSize(search, isCourseFilter, isExamFilter, user);
        List<TextExerciseListItemDTO> content = page.getResultsOnPage().stream().map(TextExerciseListItemDTO::forSearch).toList();
        return ResponseEntity.ok(new SearchResultPageDTO<>(content, page.getNumberOfPages()));
    }
}
