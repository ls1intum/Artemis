package de.tum.cit.aet.artemis.exercise.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.ExampleParticipation;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackItemDTO;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.core.dto.SearchResultPageDTO;
import de.tum.cit.aet.artemis.core.dto.pageablesearch.SearchTermPageableSearchDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastEditorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastTutorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.HeaderUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionVersion;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionResponseDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionVersionDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithComplaintDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithParticipationDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionVersionRepository;
import de.tum.cit.aet.artemis.exercise.service.SubmissionDeletionService;
import de.tum.cit.aet.artemis.exercise.service.SubmissionService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.service.BuildLogEntryService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingFeedbackSynthesizerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for managing Submission.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.ASSESSMENT_DASHBOARD)
@RestController
@RequestMapping("api/exercise/")
public class SubmissionResource {

    private static final Logger log = LoggerFactory.getLogger(SubmissionResource.class);

    private static final String ENTITY_NAME = "submission";

    @Value("${jhipster.clientApp.name}")
    private String applicationName;

    private final SubmissionRepository submissionRepository;

    private final SubmissionService submissionService;

    private final SubmissionDeletionService submissionDeletionService;

    private final BuildLogEntryService buildLogEntryService;

    private final ResultService resultService;

    private final StudentParticipationRepository studentParticipationRepository;

    private final AuthorizationCheckService authCheckService;

    private final UserRepository userRepository;

    private final ExerciseRepository exerciseRepository;

    private final SubmissionVersionRepository submissionVersionRepository;

    private final ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService;

    public SubmissionResource(SubmissionService submissionService, SubmissionDeletionService submissionDeletionService, SubmissionRepository submissionRepository,
            BuildLogEntryService buildLogEntryService, ResultService resultService, StudentParticipationRepository studentParticipationRepository,
            AuthorizationCheckService authCheckService, UserRepository userRepository, ExerciseRepository exerciseRepository,
            SubmissionVersionRepository submissionVersionRepository, ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService) {
        this.submissionService = submissionService;
        this.submissionDeletionService = submissionDeletionService;
        this.submissionRepository = submissionRepository;
        this.buildLogEntryService = buildLogEntryService;
        this.resultService = resultService;
        this.exerciseRepository = exerciseRepository;
        this.studentParticipationRepository = studentParticipationRepository;
        this.authCheckService = authCheckService;
        this.userRepository = userRepository;
        this.submissionVersionRepository = submissionVersionRepository;
        this.programmingFeedbackSynthesizerService = programmingFeedbackSynthesizerService;
    }

    /**
     * DELETE /submissions/:submissionId : delete the "id" submission.
     * <p>
     *
     * @param submissionId the id of the submission to delete
     * @return the ResponseEntity with status 200 (OK)
     */
    @Operation(summary = "Delete a submission", description = "Also deletes its results.")
    @ApiResponse(responseCode = "200", description = "The response has no body.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not an instructor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The submission does not exist or belongs to an example.", content = @Content)
    @FeatureUsage(UserFeature.EXERCISE_PARTICIPATIONS_STAFF)
    @DeleteMapping("submissions/{submissionId}")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Void> deleteSubmission(@PathVariable Long submissionId) {
        log.debug("REST request to delete Submission : {}", submissionId);

        Optional<Submission> submission = submissionRepository.findWithEagerResultsAndAssessorById(submissionId);

        // An example is deleted as a whole through the example submission endpoint. Deleting only its submission would leave an empty example behind.
        if (submission.isEmpty() || submission.get().getParticipation() instanceof ExampleParticipation) {
            log.error("Submission with id: {} cannot be deleted", submissionId);
            return ResponseEntity.notFound().build();
        }

        checkAccessPermissionAtInstructor(submission.get());
        resultService.deleteResultsOfParticipation(submission.get().getResults());
        // We have to set the results to an empty list because otherwise clearing the build log entries does not work correctly
        submission.get().setResults(Set.of());
        if (submission.get() instanceof ProgrammingSubmission programmingSubmission) {
            buildLogEntryService.deleteBuildLogEntriesForProgrammingSubmission(programmingSubmission);
        }
        submissionDeletionService.delete(submission.get());

        return ResponseEntity.ok().headers(HeaderUtil.createEntityDeletionAlert(applicationName, true, ENTITY_NAME, submissionId.toString())).build();
    }

    /**
     * GET /test-run-submissions : get test run submission for an exercise.
     * <p>
     * Only returns the users test run submission for a specific exercise
     *
     * @param exerciseId exerciseID for which all submissions should be returned
     * @return the ResponseEntity with status 200 (OK) and the list of the latest test run submission in body
     */
    @Operation(summary = "List the test run submission of the caller", description = "Creates a draft assessment for the caller if there is no manual result, even if there is an automatic one. The draft starts with the automatic feedback.")
    @ApiResponse(responseCode = "200", description = "The latest submission of the test run, or an empty list")
    @ApiResponse(responseCode = "403", description = "The caller is not at least an editor in the course, or the exercise does not belong to an exam.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The exercise does not exist.", content = @Content)
    @GetMapping("exercises/{exerciseId}/test-run-submissions")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<List<SubmissionResponseDTO>> getTestRunSubmissionsForAssessment(@PathVariable Long exerciseId) {
        log.debug("REST request to get all test run submissions for exercise {}", exerciseId);
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        if (!exercise.isExamExercise()) {
            throw new AccessForbiddenException();
        }
        User user = userRepository.getUserWithAuthorities();

        var testRunParticipations = studentParticipationRepository.findTestRunParticipationsByStudentIdAndIndividualExercisesWithEagerSubmissionsResult(user.getId(),
                List.of(exercise));
        if (!testRunParticipations.isEmpty() && testRunParticipations.getFirst().findLatestSubmission().isPresent()) {
            var latestSubmission = testRunParticipations.getFirst().findLatestSubmission().get();
            if (latestSubmission.getManualResults().isEmpty()) {
                latestSubmission.addResult(submissionService.prepareTestRunSubmissionForAssessment(latestSubmission));
            }
            latestSubmission.removeAutomaticResults();
            if (exercise instanceof ProgrammingExercise programmingExercise) {
                // The tutor also sees the automatic feedback of the draft. The exercise is passed explicitly: the exercise of the test-run participation is a lazy proxy here.
                Map<Long, List<FeedbackItemDTO>> feedbackByResultId = latestSubmission.getResults().stream().filter(Objects::nonNull)
                        .collect(Collectors.toMap(Result::getId, result -> programmingFeedbackSynthesizerService.loadFeedbackItems(result, programmingExercise, false)));
                return ResponseEntity.ok().body(List.of(SubmissionResponseDTO.of(latestSubmission, feedbackByResultId)));
            }
            return ResponseEntity.ok().body(List.of(SubmissionResponseDTO.of(latestSubmission)));
        }
        else {
            return ResponseEntity.ok(List.of());
        }
    }

    /**
     * Get /exercises/:exerciseId/submissions-with-complaints
     * <p>
     * Get all submissions associated to an exercise which have complaints in,
     * but filter out the ones that are about the tutor who is doing the request, since tutors cannot act on their own complaint
     * Additionally, filter out the ones where the student is the same as the assessor as this indicated that this is a test run.
     *
     * @param exerciseId of the exercise we are interested in
     * @return the ResponseEntity with status 200 (OK) and a list of SubmissionWithComplaintDTOs. The list can be empty.
     */
    @Operation(summary = "List the submissions with complaints for tutors", description = "Leaves out complaints about assessments of the caller, and test runs.")
    @ApiResponse(responseCode = "200", description = "The submissions with their complaints")
    @ApiResponse(responseCode = "403", description = "The caller is not at least a tutor in the course of the exercise.", content = @Content)
    @GetMapping("exercises/{exerciseId}/submissions-with-complaints")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<List<SubmissionWithComplaintDTO>> getSubmissionsWithComplaintsForAssessmentDashboard(@PathVariable Long exerciseId) {
        return ResponseEntity.ok(submissionService.getSubmissionsWithComplaintsForExercise(exerciseId, false));
    }

    /**
     * Get all complained-about assessments for the instructor dashboard, excluding test runs.
     *
     * @param exerciseId the exercise
     * @return the submissions with complaints
     */
    @Operation(summary = "List the submissions with complaints for instructors", description = "Leaves out test runs.")
    @ApiResponse(responseCode = "200", description = "The submissions with their complaints")
    @ApiResponse(responseCode = "403", description = "The caller is not an instructor in the course of the exercise.", content = @Content)
    @GetMapping("exercises/{exerciseId}/submissions-with-complaints/for-instructor")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<List<SubmissionWithComplaintDTO>> getSubmissionsWithComplaintsForInstructorAssessmentDashboard(@PathVariable Long exerciseId) {
        return ResponseEntity.ok(submissionService.getSubmissionsWithComplaintsForExercise(exerciseId, true));
    }

    /**
     * Get /exercises/:exerciseId//more-feedback-requests-with-complaints
     * <p>
     * Get all more feedback requests associated to an exercise which have more feedback requests in,
     * but filter out the ones that are about the tutor who is doing the request, since tutors cannot act on their own complaint
     * Additionally, filter out the ones where the student is the same as the assessor as this indicated that this is a test run.
     *
     * @param exerciseId of the exercise we are interested in
     * @return the ResponseEntity with status 200 (OK) and a list of SubmissionWithComplaintDTOs. The list can be empty.
     */
    @Operation(summary = "List the submissions with requests for more feedback")
    @ApiResponse(responseCode = "200", description = "The submissions with their requests")
    @ApiResponse(responseCode = "403", description = "The caller is not at least a tutor in the course of the exercise.", content = @Content)
    @GetMapping("exercises/{exerciseId}/more-feedback-requests-with-complaints")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<List<SubmissionWithComplaintDTO>> getSubmissionsWithMoreFeedbackRequestForAssessmentDashboard(@PathVariable Long exerciseId) {
        List<SubmissionWithComplaintDTO> submissionWithComplaintDTOs = submissionService.getSubmissionsWithMoreFeedbackRequestsForExercise(exerciseId);

        return ResponseEntity.ok(submissionWithComplaintDTOs);
    }

    /**
     * Search for all submissions by participant name. The result is pageable since there
     * might be hundreds of submissions in the DB.
     *
     * @param exerciseId exerciseId which submissions belongs to
     * @param search     the pageable search containing the page size and query string
     * @return The desired page, sorted and matching the given query
     */
    @Operation(summary = "Search the submissions to import as examples", description = "Finds the latest submission of each participation by the name of the participant.")
    @ApiResponse(responseCode = "200", description = "The page of submissions")
    @ApiResponse(responseCode = "400", description = "The page or the page size is less than 1, or the sorted column is missing or unknown.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not an instructor in the course of the exercise.", content = @Content)
    // The generic sort column of the search object is not documented by springdoc on its own.
    @Parameter(name = "sortedColumn", in = ParameterIn.QUERY, required = true, schema = @Schema(type = "string"))
    @FeatureUsage(UserFeature.TUTOR_TRAINING)
    @GetMapping("exercises/{exerciseId}/submissions-for-import")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<SearchResultPageDTO<SubmissionResponseDTO>> getSubmissionsOnPageWithSize(@PathVariable Long exerciseId,
            @ParameterObject SearchTermPageableSearchDTO<String> search) {
        log.debug("REST request to get all Submissions for import : {}", exerciseId);

        return ResponseEntity.ok(submissionService.getSubmissionsOnPageWithSize(search, exerciseId));
    }

    private void checkAccessPermissionAtInstructor(Submission submission) {
        Course course = findCourseFromSubmission(submission);
        User user = userRepository.getUserWithAuthorities();

        if (!authCheckService.isAtLeastInstructorInCourse(course, user)) {
            throw new AccessForbiddenException();
        }
    }

    private Course findCourseFromSubmission(Submission submission) {
        Participation participation = submission.getParticipation();
        if (participation == null) {
            throw new EntityNotFoundException("Course", "of submission " + submission.getId());
        }
        Course course = participation.getExercise() != null ? participation.getExercise().getCourseViaExerciseGroupOrCourseMember() : null;
        if (course == null) {
            course = studentParticipationRepository.findByIdElseThrow(participation.getId()).getExercise().getCourseViaExerciseGroupOrCourseMember();
        }
        if (course == null) {
            throw new EntityNotFoundException("Course", "of submission " + submission.getId());
        }
        return course;
    }

    /**
     * GET /submissions/{submissionId}/versions : get all submission versions for a given submission
     * {@link SubmissionVersion} are used in exams and store every submission a student has made.
     * <p>
     * A submission version is created every time a student clicks save or every 30s when the current state is saved
     *
     * @param submissionId the id of the submission for which all versions should be returned
     * @return the ResponseEntity with status 200 (OK) and with body a list of {@link SubmissionVersionDTO} for the given submission
     */

    @Operation(summary = "List the saved versions of a submission")
    @ApiResponse(responseCode = "200", description = "The versions of the submission")
    @ApiResponse(responseCode = "403", description = "The caller is not an instructor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The submission does not exist.", content = @Content)
    @FeatureUsage(UserFeature.EXERCISE_PARTICIPATIONS_STAFF)
    @GetMapping("submissions/{submissionId}/versions")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<List<SubmissionVersionDTO>> getSubmissionVersions(@PathVariable long submissionId) {
        var submission = submissionRepository.findByIdElseThrow(submissionId);
        authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.INSTRUCTOR, submission.getParticipation().getExercise(), userRepository.getUser());
        var reference = SubmissionWithParticipationDTO.of(submission);
        var versions = submissionVersionRepository.findVersionRowsBySubmissionId(submissionId).stream()
                .map(row -> new SubmissionVersionDTO(row.id(), row.createdDate(), row.content(), reference)).toList();
        return ResponseEntity.ok(versions);
    }
}
