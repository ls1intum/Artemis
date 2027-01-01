package de.tum.cit.aet.artemis.exercise.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.dto.PagedSearchDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastTutorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.web.util.PaginationUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ParticipationFilter;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.DetailedParticipationDTO;
import de.tum.cit.aet.artemis.exercise.dto.DetailedResultDTO;
import de.tum.cit.aet.artemis.exercise.dto.DetailedSubmissionDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationManagementDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationNameExportDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentParticipationDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionDetailRowDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.service.ParticipationAuthorizationCheckService;
import de.tum.cit.aet.artemis.exercise.service.ParticipationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for retrieving information about participations.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.EXERCISE_PARTICIPATIONS_STAFF)
@RestController
@RequestMapping("api/exercise/")
public class ParticipationRetrievalResource {

    private static final Logger log = LoggerFactory.getLogger(ParticipationRetrievalResource.class);

    private final ParticipationService participationService;

    private final AuthorizationCheckService authCheckService;

    private final ParticipationAuthorizationCheckService participationAuthCheckService;

    private final ExerciseRepository exerciseRepository;

    private final UserRepository userRepository;

    private final StudentParticipationRepository studentParticipationRepository;

    private final SubmissionRepository submissionRepository;

    public ParticipationRetrievalResource(ParticipationService participationService, ExerciseRepository exerciseRepository, AuthorizationCheckService authCheckService,
            ParticipationAuthorizationCheckService participationAuthCheckService, UserRepository userRepository, StudentParticipationRepository studentParticipationRepository,
            SubmissionRepository submissionRepository) {
        this.participationService = participationService;
        this.exerciseRepository = exerciseRepository;
        this.authCheckService = authCheckService;
        this.participationAuthCheckService = participationAuthCheckService;
        this.userRepository = userRepository;
        this.studentParticipationRepository = studentParticipationRepository;
        this.submissionRepository = submissionRepository;
    }

    /**
     * GET /participations/:participationId : get the participation for the given "participationId" including its latest result.
     *
     * @param participationId the participationId of the participation to retrieve
     * @return the ResponseEntity with status 200 (OK) and with body the participation, or with status 404 (Not Found)
     */
    @Operation(summary = "Get a participation with its results", description = "Leaves out the results that the caller may not see yet.")
    @ApiResponse(responseCode = "200", description = "The participation with its submissions and results")
    @ApiResponse(responseCode = "403", description = "The caller has no access to the participation.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The participation does not exist.", content = @Content)
    @FeatureUsage(UserFeature.EXERCISE_PARTICIPATION)
    @GetMapping("participations/{participationId}/with-latest-result")
    @EnforceAtLeastStudent
    public ResponseEntity<StudentParticipationDTO> getParticipationWithLatestResult(@PathVariable Long participationId) {
        log.debug("REST request to get Participation : {}", participationId);
        StudentParticipation participation = studentParticipationRepository.findByIdWithResultsElseThrow(participationId);
        participationAuthCheckService.checkCanAccessParticipationElseThrow(participation);

        // Map only the results the owning student may already see, so the score of a not-yet-released manual assessment does not leak here as it does not through the dedicated
        // student endpoints. The participation itself is always returned; the hidden results are filtered out while mapping, never by mutating the loaded submissions (their result
        // collection uses orphan removal, so dropping an entry could delete the result).
        var response = StudentParticipationDTO.ofWithLatestResult(participation, participationAuthCheckService.visibleResultIds(participation));
        return ResponseEntity.ok(canSeeParticipant(participation) ? response : response.withoutParticipantInformation());
    }

    /**
     * GET /participations/:participationId : get the participation for the given "participationId".
     *
     * @param participationId the participationId of the participation to retrieve
     * @return the ResponseEntity with status 200 (OK) and with body the participation, or with status 404 (Not Found)
     */
    @Operation(summary = "Get a participation")
    @ApiResponse(responseCode = "200", description = "The participation without its submissions")
    @ApiResponse(responseCode = "403", description = "The caller neither owns the participation nor is at least a tutor in the course.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The participation does not exist.", content = @Content)
    @FeatureUsage(UserFeature.EXERCISE_PARTICIPATION)
    @GetMapping("participations/{participationId}")
    @EnforceAtLeastStudent
    public ResponseEntity<StudentParticipationDTO> getParticipationForCurrentUser(@PathVariable Long participationId) {
        log.debug("REST request to get participation : {}", participationId);
        StudentParticipation participation = studentParticipationRepository.findByIdWithEagerTeamStudentsElseThrow(participationId);
        User user = userRepository.getUserWithAuthorities();
        checkAccessPermissionOwner(participation, user);
        var response = StudentParticipationDTO.ofForCurrentUser(participation);
        return ResponseEntity.ok(canSeeParticipant(participation) ? response : response.withoutParticipantInformation());
    }

    private void checkAccessPermissionAtLeastInstructor(StudentParticipation participation, User user) {
        Course course = findCourseFromParticipation(participation);
        authCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.INSTRUCTOR, course, user);
    }

    private void checkAccessPermissionOwner(StudentParticipation participation, User user) {
        if (!authCheckService.isOwnerOfParticipation(participation)) {
            Course course = findCourseFromParticipation(participation);
            authCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.TEACHING_ASSISTANT, course, user);
        }
    }

    private Course findCourseFromParticipation(StudentParticipation participation) {
        Course course = null;
        Exercise exercise = participation.getExercise();
        if (exercise != null) {
            course = exercise.getCourseViaExerciseGroupOrCourseMember();
        }
        if (course == null) {
            Exercise loadedExercise = studentParticipationRepository.findByIdElseThrow(participation.getId()).getExercise();
            if (loadedExercise != null) {
                course = loadedExercise.getCourseViaExerciseGroupOrCourseMember();
            }
        }
        if (course == null) {
            throw new EntityNotFoundException("Course", "of participation " + participation.getId());
        }
        return course;
    }

    /**
     * fetches all submissions of a specific participation
     *
     * @param participationId the id of the participation
     * @return all submissions that belong to the participation
     */
    @Operation(summary = "List the submissions of a participation")
    @ApiResponse(responseCode = "200", description = "The submissions with their results and the exercise")
    @ApiResponse(responseCode = "403", description = "The caller is not an instructor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The participation does not exist.", content = @Content)
    @GetMapping("participations/{participationId}/submissions")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<List<DetailedSubmissionDTO>> getSubmissionsOfParticipation(@PathVariable Long participationId) {
        StudentParticipation participation = studentParticipationRepository.findByIdElseThrow(participationId);
        User user = userRepository.getUserWithAuthorities();
        checkAccessPermissionAtLeastInstructor(participation, user);
        DetailedParticipationDTO participationWithExercise = DetailedParticipationDTO.withExercise(participation);
        List<SubmissionDetailRowDTO> submissions = submissionRepository.findDetailRowsByParticipationIds(List.of(participationId));
        Map<Long, List<DetailedResultDTO>> results = findResultsWithAssessor(submissions);
        return ResponseEntity.ok(submissions.stream().map(submission -> DetailedSubmissionDTO.of(submission, participation.getInitializationDate(), participationWithExercise,
                results.getOrDefault(submission.submission().id(), List.of()))).toList());
    }

    private Map<Long, List<DetailedResultDTO>> findResultsWithAssessor(List<SubmissionDetailRowDTO> submissions) {
        if (submissions.isEmpty()) {
            return Map.of();
        }
        return submissionRepository.findResultRowsWithAssessorBySubmissionIds(submissions.stream().map(submission -> submission.submission().id()).toList()).stream()
                .collect(Collectors.groupingBy(row -> row.result().submissionId(),
                        Collectors.mapping(row -> DetailedResultDTO.of(row.result(), row.assessor()), Collectors.toCollection(ArrayList::new))));
    }

    /**
     * GET /exercises/:exerciseId/participations/page : get paginated participations for the participation management view.
     *
     * @param exerciseId      the exercise to query
     * @param search          search parameters including pagination, sorting, search term, and filter
     * @param scoreRangeLower the optional lower bound of the score range in percent
     * @param scoreRangeUpper the optional upper bound of the score range in percent
     * @return a paginated list of ParticipationManagementDTO with pagination headers
     */
    @Operation(summary = "Search the participations of a course exercise")
    @ApiResponse(responseCode = "200", description = "The page of participations", headers = {
            @Header(name = "X-Total-Count", description = "The total number of elements over all pages", schema = @Schema(type = "integer", format = "int64")) })
    @ApiResponse(responseCode = "400", description = "The page, the page size or the filter is invalid.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least a tutor in the course, the exercise belongs to an exam, or the search uses the names of participants while they are hidden.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The exercise does not exist.", content = @Content)
    @GetMapping("exercises/{exerciseId}/participations/page")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<List<ParticipationManagementDTO>> getParticipationsPage(@PathVariable Long exerciseId, @ParameterObject @Valid PagedSearchDTO search,
            @Parameter(description = "The lower limit of the score in percent") @RequestParam(required = false) Integer scoreRangeLower,
            @Parameter(description = "The upper limit of the score in percent") @RequestParam(required = false) Integer scoreRangeUpper) {
        return getParticipationsPageForKind(exerciseId, search, scoreRangeLower, scoreRangeUpper, false);
    }

    /**
     * Returns the exam participation management page, which requires an instructor.
     *
     * @param exerciseId      the exam exercise whose participations to load
     * @param search          the filtering, sorting and pagination parameters
     * @param scoreRangeLower the optional lower bound of the score range in percent
     * @param scoreRangeUpper the optional upper bound of the score range in percent
     * @return the participation page with pagination headers
     */
    @Operation(summary = "Search the participations of an exam exercise")
    @ApiResponse(responseCode = "200", description = "The page of participations", headers = {
            @Header(name = "X-Total-Count", description = "The total number of elements over all pages", schema = @Schema(type = "integer", format = "int64")) })
    @ApiResponse(responseCode = "400", description = "The page, the page size or the filter is invalid.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not an instructor in the course, or the exercise does not belong to an exam.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The exercise does not exist.", content = @Content)
    @GetMapping("exercises/{exerciseId}/participations/page/for-exam")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<List<ParticipationManagementDTO>> getExamParticipationsPage(@PathVariable Long exerciseId, @ParameterObject @Valid PagedSearchDTO search,
            @Parameter(description = "The lower limit of the score in percent") @RequestParam(required = false) Integer scoreRangeLower,
            @Parameter(description = "The upper limit of the score in percent") @RequestParam(required = false) Integer scoreRangeUpper) {
        return getParticipationsPageForKind(exerciseId, search, scoreRangeLower, scoreRangeUpper, true);
    }

    private ResponseEntity<List<ParticipationManagementDTO>> getParticipationsPageForKind(Long exerciseId, PagedSearchDTO search, Integer scoreRangeLower, Integer scoreRangeUpper,
            boolean examExercise) {
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        if (examExercise ? !exercise.isExamExercise() : !exercise.isCourseExercise()) {
            throw new AccessForbiddenException("The exercise does not belong to the requested course or exam context");
        }

        boolean hideParticipant = shouldHideParticipantInformation(exercise, search.searchTerm(), search.sortedColumn());
        Set<ParticipationFilter> filters;
        try {
            filters = ParticipationFilter.parse(search.filterProp());
        }
        catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage(), exception);
        }
        Page<ParticipationManagementDTO> page = participationService.findParticipationsForExercise(exercise, search, filters, scoreRangeLower, scoreRangeUpper);
        if (hideParticipant) {
            page = page.map(ParticipationManagementDTO::withoutParticipantInformation);
        }

        HttpHeaders headers = PaginationUtil.generatePaginationHttpHeaders(ServletUriComponentsBuilder.fromCurrentRequest(), page);
        return ResponseEntity.ok().headers(headers).body(page.getContent());
    }

    /**
     * GET /exercises/:exerciseId/participations/names : get participant names for all participations of the given exercise.
     *
     * @param exerciseId the exercise to query
     * @return list of {@link ParticipationNameExportDTO}, one entry per participation
     */
    @Operation(summary = "List the names of the participants of an exercise")
    @ApiResponse(responseCode = "200", description = "One entry for each participation")
    @ApiResponse(responseCode = "403", description = "The caller is not an instructor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The exercise does not exist.", content = @Content)
    @GetMapping("exercises/{exerciseId}/participations/names")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<List<ParticipationNameExportDTO>> getParticipationNamesForExport(@PathVariable Long exerciseId) {
        log.debug("REST request to export participation names for Exercise {}", exerciseId);

        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);

        List<ParticipationNameExportDTO> result = participationService.getParticipationNamesForExport(exercise);
        return ResponseEntity.ok(result);
    }

    private boolean canSeeParticipant(StudentParticipation participation) {
        return participationAuthCheckService.canSeeParticipantInformation(participation);
    }

    private boolean shouldHideParticipantInformation(Exercise exercise, String searchTerm, String sortedColumn) {
        if (participationAuthCheckService.canSeeParticipantInformation(exercise)) {
            return false;
        }
        // Filtering or ordering by identity would let tutors correlate an anonymous participation with a known student.
        if (StringUtils.hasText(searchTerm) || "participantName".equals(sortedColumn) || "participantIdentifier".equals(sortedColumn) || "buildPlanId".equals(sortedColumn)) {
            throw new AccessForbiddenException("Participant identity search and sorting are unavailable during anonymous assessment.");
        }
        return true;
    }

}
