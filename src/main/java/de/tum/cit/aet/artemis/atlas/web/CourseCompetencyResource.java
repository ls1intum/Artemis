package de.tum.cit.aet.artemis.atlas.web;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.validation.Valid;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyContributionDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyGenerationRequestDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyImportOptionsDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyProgressDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyRelationDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyWithTailRelationDTO;
import de.tum.cit.aet.artemis.atlas.dto.CourseCompetencyProgressDTO;
import de.tum.cit.aet.artemis.atlas.dto.CourseCompetencyResponseDTO;
import de.tum.cit.aet.artemis.atlas.dto.UpdateCourseCompetencyRelationDTO;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyProgressRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyRelationRepository;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.service.competency.CompetencyProgressService;
import de.tum.cit.aet.artemis.atlas.service.competency.CompetencyRelationService;
import de.tum.cit.aet.artemis.atlas.service.competency.CompetencyValidationService;
import de.tum.cit.aet.artemis.atlas.service.competency.CompetencyWithTailRelation;
import de.tum.cit.aet.artemis.atlas.service.competency.CourseCompetencyReadService;
import de.tum.cit.aet.artemis.atlas.service.competency.CourseCompetencyService;
import de.tum.cit.aet.artemis.core.config.openapi.NullableSuccessBody;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.dto.SearchResultPageDTO;
import de.tum.cit.aet.artemis.core.dto.SortingOrder;
import de.tum.cit.aet.artemis.core.dto.pageablesearch.CompetencyPageableSearchDTO;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.allowedScopes.AgentScope;
import de.tum.cit.aet.artemis.core.security.allowedScopes.AllowedScopes;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastEditorInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastStudentInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastStudentInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInLectureUnit.EnforceAtLeastStudentInLectureUnit;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.iris.api.IrisCompetencyApi;
import de.tum.cit.aet.artemis.iris.dto.IrisCompetencyRecommendationDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

@Conditional(AtlasEnabled.class)
@Lazy
@FeatureUsage(UserFeature.COMPETENCY_MANAGEMENT)
@RestController
@RequestMapping("api/atlas/")
public class CourseCompetencyResource {

    private static final String ENTITY_NAME = "courseCompetency";

    private static final String FORBIDDEN = "The caller lacks the required role in the course.";

    private static final String FORBIDDEN_WITH_SCOPE = "The caller lacks the required role in the course, or the token lacks a scope this operation needs.";

    private static final String WRONG_COURSE = "The competency does not belong to the course.";

    private static final String COMPETENCY_NOT_FOUND = "The competency does not exist.";

    private static final String COURSE_NOT_FOUND = "The course does not exist.";

    private static final Logger log = LoggerFactory.getLogger(CourseCompetencyResource.class);

    private final UserRepository userRepository;

    private final CourseCompetencyService courseCompetencyService;

    private final CourseCompetencyReadService courseCompetencyReadService;

    private final CourseRepository courseRepository;

    private final CompetencyProgressService competencyProgressService;

    private final CompetencyProgressRepository competencyProgressRepository;

    private final CompetencyRelationRepository competencyRelationRepository;

    private final CompetencyRelationService competencyRelationService;

    private final Optional<IrisCompetencyApi> irisCompetencyApi;

    private final CourseCompetencyRepository courseCompetencyRepository;

    private final AuthorizationCheckService authorizationCheckService;

    public CourseCompetencyResource(UserRepository userRepository, CourseCompetencyService courseCompetencyService, CourseCompetencyReadService courseCompetencyReadService,
            CourseCompetencyRepository courseCompetencyRepository, CourseRepository courseRepository, CompetencyProgressService competencyProgressService,
            CompetencyProgressRepository competencyProgressRepository, CompetencyRelationRepository competencyRelationRepository,
            CompetencyRelationService competencyRelationService, Optional<IrisCompetencyApi> irisCompetencyApi, AuthorizationCheckService authorizationCheckService) {
        this.userRepository = userRepository;
        this.courseCompetencyService = courseCompetencyService;
        this.courseCompetencyReadService = courseCompetencyReadService;
        this.courseCompetencyRepository = courseCompetencyRepository;
        this.courseRepository = courseRepository;
        this.competencyProgressService = competencyProgressService;
        this.competencyProgressRepository = competencyProgressRepository;
        this.competencyRelationRepository = competencyRelationRepository;
        this.competencyRelationService = competencyRelationService;
        this.irisCompetencyApi = irisCompetencyApi;
        this.authorizationCheckService = authorizationCheckService;
    }

    /**
     * GET /course-competencies/:competencyId/title : Returns the title of the course competency with the given id
     *
     * @param competencyId the id of the course competency
     * @return the title of the course competency wrapped in an ResponseEntity or 404 Not Found if no competency with that id exists
     */
    @FeatureUsage(UserFeature.COMPETENCY_PROGRESS)
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping("course-competencies/{competencyId}/title")
    @EnforceAtLeastStudent
    @Operation(summary = "Get the title of a course competency")
    @ApiResponse(responseCode = "200", description = "The title", content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE, schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    @ApiResponse(responseCode = "404", description = COMPETENCY_NOT_FOUND, content = @Content)
    public ResponseEntity<String> getCompetencyTitle(@PathVariable long competencyId) {
        Long courseId = courseCompetencyRepository.findCourseIdById(competencyId).orElse(null);
        if (courseId == null) {
            return ResponseEntity.notFound().build();
        }
        authorizationCheckService.checkIsAtLeastRoleInCourseElseThrow(Role.STUDENT, courseId);
        final var title = courseCompetencyRepository.getCompetencyTitle(competencyId);
        return title == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(title);
    }

    /**
     * GET courses/{courseId}/course-competencies/titles : Returns the titles of all course competencies. Used for a validator in the client
     *
     * @param courseId  the id of the current course
     * @param excludeId optional id of the competency to exclude from the returned titles
     * @return the titles of all course competencies
     */
    @GetMapping("courses/{courseId}/course-competencies/titles")
    @EnforceAtLeastEditorInCourse
    @Operation(summary = "List the titles of the course competencies of a course", description = "Set excludeId to leave out the title of one competency, for example the one being edited.")
    @ApiResponse(responseCode = "200", description = "The titles")
    @ApiResponse(responseCode = "400", description = "excludeId is not a number.", content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    public ResponseEntity<List<String>> getCourseCompetencyTitles(@PathVariable Long courseId, @RequestParam(required = false) Long excludeId) {
        final var titles = courseCompetencyRepository.findAllTitlesByCourseIdExcludingCompetencyId(courseId, excludeId);
        return ResponseEntity.ok(titles);
    }

    /**
     * GET courses/:courseId/competencies/:competencyId : gets the competency with the specified id including its related exercises and lecture units
     * This method also calculates the user progress
     *
     * @param competencyId the id of the competency to retrieve
     * @param courseId     the id of the course to which the competency belongs
     * @return the ResponseEntity with status 200 (OK) and with body the competency, or with status 404 (Not Found)
     */
    @FeatureUsage(UserFeature.COMPETENCY_PROGRESS)
    @GetMapping("courses/{courseId}/course-competencies/{competencyId}")
    @EnforceAtLeastStudentInCourse
    @AllowedScopes(AgentScope.COMPETENCIES_READ)
    @Operation(summary = "Get one course competency", description = "Returns a competency or prerequisite of the course with its linked exercises and lecture units, as far as the caller may see them.")
    @ApiResponse(responseCode = "200", description = "The competency or prerequisite")
    @ApiResponse(responseCode = "400", description = WRONG_COURSE, content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN_WITH_SCOPE, content = @Content)
    @ApiResponse(responseCode = "404", description = COMPETENCY_NOT_FOUND, content = @Content)
    public ResponseEntity<CourseCompetencyResponseDTO> getCourseCompetency(@PathVariable long competencyId, @PathVariable long courseId) {
        log.info("REST request to get Competency : {}", competencyId);
        var currentUser = userRepository.getUserWithCourseRolesAndAuthorities();
        var competency = courseCompetencyRepository.getArbitraryValueElseThrow(courseCompetencyReadService.findOverviewWithProgress(competencyId, currentUser.getId()),
                Long.toString(competencyId));
        checkCourseForCompetency(courseId, competency.courseId());

        return ResponseEntity.ok(courseCompetencyReadService.addVisibleLearningObjects(competency, currentUser));
    }

    /**
     * GET courses/:courseId/course-competencies : gets all the course competencies of a course
     *
     * @param courseId The id of the course for which the competencies should be fetched
     * @param filter   Whether to filter out competencies that are not linked to any learning objects
     * @return the ResponseEntity with status 200 (OK) and with body the found competencies
     */
    @FeatureUsage(UserFeature.COMPETENCY_PROGRESS)
    @GetMapping("courses/{courseId}/course-competencies")
    @EnforceAtLeastStudentInCourse
    @AllowedScopes(AgentScope.COMPETENCIES_READ)
    @Operation(summary = "List all competencies and prerequisites of a course", description = """
            Returns every competency and prerequisite of the course. Each one carries the caller's own learning \
            progress. Set filter=true to leave out those not linked to any exercise or lecture unit.""")
    @ApiResponse(responseCode = "200", description = "The competencies and prerequisites, ordered by id")
    @ApiResponse(responseCode = "400", description = "filter is not a boolean.", content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN_WITH_SCOPE, content = @Content)
    public ResponseEntity<List<CourseCompetencyResponseDTO>> getCourseCompetenciesWithProgress(@PathVariable long courseId, @RequestParam(defaultValue = "false") boolean filter) {
        log.debug("REST request to get competencies for course with id: {}", courseId);
        User user = userRepository.getUserWithAuthorities();
        return ResponseEntity.ok(courseCompetencyReadService.findCourseCompetenciesWithProgress(courseId, user.getId(), filter));
    }

    /**
     * GET courses/:courseId/course-competencies/:competencyId/student-progress gets the course competency progress for a user
     *
     * @param courseId     the id of the course to which the competency belongs
     * @param competencyId the id of the course competency for which to get the progress
     * @return the ResponseEntity with status 200 (OK) and with the competency course performance in the body
     */
    @FeatureUsage(UserFeature.COMPETENCY_PROGRESS)
    @GetMapping("courses/{courseId}/course-competencies/{competencyId}/student-progress")
    @EnforceAtLeastStudentInCourse
    @NullableSuccessBody
    @Operation(summary = "Get your progress in a course competency", description = "Returns the stored progress of the caller.")
    @ApiResponse(responseCode = "200", description = "The progress. The response has no body if there is none.")
    @ApiResponse(responseCode = "400", description = WRONG_COURSE, content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    @ApiResponse(responseCode = "404", description = COMPETENCY_NOT_FOUND, content = @Content)
    public ResponseEntity<CompetencyProgressDTO> getCompetencyStudentProgress(@PathVariable long courseId, @PathVariable long competencyId) {
        log.debug("REST request to get student progress for competency: {}", competencyId);
        var competency = courseCompetencyRepository.findByIdElseThrow(competencyId);
        checkCourseForCompetency(courseId, competency);
        return ResponseEntity.ok(competencyProgressRepository.findStudentProgress(competencyId, userRepository.getUserIdElseThrow()).orElse(null));
    }

    /**
     * PUT courses/:courseId/course-competencies/:competencyId/student-progress recalculates and stores the course competency progress for a user
     *
     * @param courseId     the id of the course to which the competency belongs
     * @param competencyId the id of the course competency for which to recalculate the progress
     * @return the ResponseEntity with status 200 (OK) and with the competency course performance in the body
     */
    @FeatureUsage(UserFeature.COMPETENCY_PROGRESS)
    @PutMapping("courses/{courseId}/course-competencies/{competencyId}/student-progress")
    @EnforceAtLeastStudentInCourse
    @NullableSuccessBody
    @Operation(summary = "Recalculate your progress in a course competency", description = "Calculates the progress of the caller again, stores it and returns it.")
    @ApiResponse(responseCode = "200", description = "The progress. The response has no body if there is none.")
    @ApiResponse(responseCode = "400", description = WRONG_COURSE, content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    @ApiResponse(responseCode = "404", description = COMPETENCY_NOT_FOUND, content = @Content)
    public ResponseEntity<CompetencyProgressDTO> recalculateCompetencyStudentProgress(@PathVariable long courseId, @PathVariable long competencyId) {
        log.debug("REST request to recalculate student progress for competency: {}", competencyId);
        var competency = courseCompetencyRepository.findByIdElseThrow(competencyId);
        checkCourseForCompetency(courseId, competency);
        var progress = competencyProgressService.updateCompetencyProgress(competency, userRepository.getUserWithAuthorities());
        return ResponseEntity.ok(CompetencyProgressDTO.of(progress));
    }

    /**
     * GET courses/:courseId/course-competencies/:competencyId/course-progress gets the competency progress for the whole course
     *
     * @param courseId     the id of the course to which the competency belongs
     * @param competencyId the id of the course competency for which to get the progress
     * @return the ResponseEntity with status 200 (OK) and with the course competency course performance in the body
     */
    @GetMapping("courses/{courseId}/course-competencies/{competencyId}/course-progress")
    @EnforceAtLeastEditorInCourse
    @Operation(summary = "Get the progress of the course in a course competency")
    @ApiResponse(responseCode = "200", description = "How many students of the course have progress in the competency, how many of them mastered it, and the mean of the average scores of its exercises")
    @ApiResponse(responseCode = "400", description = WRONG_COURSE, content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    @ApiResponse(responseCode = "404", description = "The course or the competency does not exist.", content = @Content)
    public ResponseEntity<CourseCompetencyProgressDTO> getCompetencyCourseProgress(@PathVariable long courseId, @PathVariable long competencyId) {
        log.debug("REST request to get course progress for competency: {}", competencyId);
        var course = courseRepository.findByIdElseThrow(courseId);
        int masteryThreshold = courseCompetencyRepository.getArbitraryValueElseThrow(courseCompetencyRepository.findMasteryThresholdById(competencyId),
                Long.toString(competencyId));
        if (!courseCompetencyRepository.existsByIdAndCourseId(competencyId, courseId)) {
            throw new BadRequestAlertException("The competency does not belong to the course", "courseCompetency", "competencyCourseMismatch");
        }

        var progress = competencyProgressService.getCompetencyCourseProgress(competencyId, masteryThreshold, course);

        return ResponseEntity.ok(progress);
    }

    /**
     * GET courses/:courseId/course-competencies/course-progress : gets the course progress for all competencies of a course
     *
     * @param courseId the id of the course for which to get the progress
     * @return the ResponseEntity with status 200 (OK) and with body the list of course competency progress DTOs
     */
    @GetMapping("courses/{courseId}/course-competencies/course-progress")
    @EnforceAtLeastEditorInCourse
    @Operation(summary = "List the progress of the course in all its course competencies")
    @ApiResponse(responseCode = "200", description = "The progress of the course in each competency")
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    @ApiResponse(responseCode = "404", description = COURSE_NOT_FOUND, content = @Content)
    public ResponseEntity<List<CourseCompetencyProgressDTO>> getAllCompetenciesCourseProgress(@PathVariable long courseId) {
        log.debug("REST request to get course progress for all competencies in course: {}", courseId);
        var course = courseRepository.findByIdElseThrow(courseId);
        var progressList = courseCompetencyService.getCourseProgressForAllCompetencies(course);
        return ResponseEntity.ok(progressList);
    }

    /**
     * Search for all course competencies by title, description, course title and semester. The result is pageable.
     *
     * @param search The pageable search containing the page size, page number and search terms
     * @return The desired page, sorted and matching the given query
     */
    @GetMapping("course-competencies/for-import")
    @EnforceAtLeastStudent
    @ManualConfig
    @Operation(summary = "Search the course competencies you can import", description = """
            Returns one page of the competencies and prerequisites that match every given text. It covers the courses in which \
            the caller is an editor or instructor, and all courses for an administrator with elevated access.""")
    // Spring still binds the search object, but springdoc would leave out its generic sort column. The parameters are declared as PageUtil checks them instead.
    @Parameter(name = "page", in = ParameterIn.QUERY, required = true, description = "The page number, starting at 1", schema = @Schema(type = "integer", format = "int32", minimum = "1"))
    @Parameter(name = "pageSize", in = ParameterIn.QUERY, required = true, description = "The number of competencies per page", schema = @Schema(type = "integer", format = "int32", minimum = "1"))
    @Parameter(name = "sortedColumn", in = ParameterIn.QUERY, required = true, description = "ID, TITLE, COURSE_TITLE or SEMESTER", schema = @Schema(type = "string"))
    @Parameter(name = "sortingOrder", in = ParameterIn.QUERY, description = "Sorts descending if missing", schema = @Schema(implementation = SortingOrder.class))
    @Parameter(name = "title", in = ParameterIn.QUERY, description = "Part of the title. Matches every competency if missing or empty", schema = @Schema(type = "string"))
    @Parameter(name = "description", in = ParameterIn.QUERY, description = "Part of the description. Matches every competency if missing or empty", schema = @Schema(type = "string"))
    @Parameter(name = "courseTitle", in = ParameterIn.QUERY, description = "Part of the course title. Matches every course if missing or empty", schema = @Schema(type = "string"))
    @Parameter(name = "semester", in = ParameterIn.QUERY, description = "The exact semester of the course. Matches every semester if missing or empty", schema = @Schema(type = "string"))
    @ApiResponse(responseCode = "200", description = "The requested page. resultsOnPage is omitted when the page is empty.")
    @ApiResponse(responseCode = "400", description = "The page, the page size or the sorted column is missing, or a query parameter is invalid.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller lacks the student role.", content = @Content)
    public ResponseEntity<SearchResultPageDTO<CourseCompetencyResponseDTO>> getCompetenciesForImport(@Parameter(hidden = true) CompetencyPageableSearchDTO search) {
        final var user = userRepository.getUserWithAuthorities();
        return ResponseEntity.ok(courseCompetencyReadService.getOnPageWithSizeForImport(search, user));
    }

    /**
     * POST courses/{courseId}/course-competencies/import-all : Imports all course competencies of the source course (and optionally their relations) into another.
     *
     * @param courseId      the id of the course to import into
     * @param importOptions the options for the import
     * @return the ResponseEntity with status 201 (Created) and with body containing the imported competencies (and relations)
     * @throws URISyntaxException if the Location URI syntax is incorrect
     */
    @PostMapping("courses/{courseId}/course-competencies/import-all")
    @EnforceAtLeastEditorInCourse
    @Operation(summary = "Import all competencies and prerequisites of a course", description = """
            Copies all competencies and prerequisites of another course into this one. sourceCourseId is required and must not \
            be this course. The caller must be at least an editor in both courses. competencyIds is not used.""")
    @ApiResponse(responseCode = "201", description = "The competencies and prerequisites were imported.")
    @ApiResponse(responseCode = "400", description = "sourceCourseId is missing or is this course.", content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    @ApiResponse(responseCode = "404", description = "The course or the source course does not exist.", content = @Content)
    public ResponseEntity<Set<CompetencyWithTailRelationDTO>> importAllCompetenciesFromCourse(@PathVariable long courseId, @RequestBody CompetencyImportOptionsDTO importOptions)
            throws URISyntaxException {
        log.info("REST request to all course competencies from course {} into course {}", importOptions.sourceCourseId(), courseId);

        long sourceCourseId = CompetencyValidationService.sourceCourseIdForImport(importOptions, courseId, ENTITY_NAME);
        var targetCourse = courseRepository.findByIdElseThrow(courseId);
        var sourceCourse = courseRepository.findByIdElseThrow(sourceCourseId);
        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.EDITOR, sourceCourse, null);

        var competencies = courseCompetencyRepository.findAllForCourseWithExercisesAndLectureUnitsAndLecturesAndAttachments(sourceCourse.getId());
        Set<CompetencyWithTailRelation> importedCompetencies = courseCompetencyService.importCourseCompetencies(targetCourse, competencies, importOptions);

        return ResponseEntity.created(new URI("/api/atlas/courses/" + courseId + "/competencies/")).body(importedCompetencies.stream()
                .map(imported -> new CompetencyWithTailRelationDTO(CourseCompetencyResponseDTO.of(imported.competency()), imported.tailRelations())).collect(Collectors.toSet()));
    }

    // Competency Relation Endpoints

    /**
     * GET courses/:courseId/course-competencies/relations get the relations for the course
     *
     * @param courseId the id of the course to which the relations belong
     * @return the ResponseEntity with status 200 (OK) and with a list of relations for the course
     */
    @GetMapping("courses/{courseId}/course-competencies/relations")
    @EnforceAtLeastEditorInCourse
    @AllowedScopes(AgentScope.COMPETENCIES_READ)
    @Operation(summary = "List the relations between competencies", description = "Returns the edges of the competency graph of the course: tail, head and relation type, by competency id.")
    @ApiResponse(responseCode = "200", description = "The relations")
    @ApiResponse(responseCode = "403", description = FORBIDDEN_WITH_SCOPE, content = @Content)
    public ResponseEntity<Set<CompetencyRelationDTO>> getCompetencyRelations(@PathVariable long courseId) {
        log.debug("REST request to get relations for course: {}", courseId);

        return ResponseEntity.ok(competencyRelationRepository.findRelationDTOsByCourseId(courseId));
    }

    /**
     * POST courses/:courseId/course-competencies/relations create a new relation
     *
     * @param courseId the id of the course to which the competencies belong
     * @param relation the relation to create
     * @return the ResponseEntity with status 200 (OK)
     */
    @PostMapping("courses/{courseId}/course-competencies/relations")
    @EnforceAtLeastEditorInCourse
    @AllowedScopes(AgentScope.COMPETENCIES_WRITE)
    @Operation(summary = "Create a relation between two competencies", description = """
            Adds an edge to the competency graph. Tail and head must be competencies of this course. The request is \
            rejected with 400 if the relation type is missing or the relation would create a circular dependency.""")
    @ApiResponse(responseCode = "200", description = "The created relation")
    @ApiResponse(responseCode = "400", description = "The relation type is missing, a competency does not belong to the course, or the relation would create a circular dependency.", content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN_WITH_SCOPE, content = @Content)
    @ApiResponse(responseCode = "404", description = "The course or one of the competencies does not exist.", content = @Content)
    public ResponseEntity<CompetencyRelationDTO> createCompetencyRelation(@PathVariable long courseId, @RequestBody CompetencyRelationDTO relation) {
        var tailId = relation.tailCompetencyId();
        var headId = relation.headCompetencyId();
        log.info("REST request to create a relation between competencies {} and {}", tailId, headId);
        var course = courseRepository.findByIdElseThrow(courseId);

        var tailCompetency = courseCompetencyRepository.findByIdElseThrow(tailId);
        checkCourseForCompetency(courseId, tailCompetency);
        var headCompetency = courseCompetencyRepository.findByIdElseThrow(headId);
        checkCourseForCompetency(courseId, headCompetency);

        var createdRelation = competencyRelationService.createCompetencyRelation(tailCompetency, headCompetency, relation.relationType(), course);

        return ResponseEntity.ok(CompetencyRelationDTO.of(createdRelation));
    }

    /**
     * DELETE courses/:courseId/course-competencies/relations/:competencyRelationId delete a relation
     *
     * @param courseId             the id of the course
     * @param competencyRelationId the id of the competency relation
     * @return the ResponseEntity with status 200 (OK)
     */
    @DeleteMapping("courses/{courseId}/course-competencies/relations/{relationId}")
    @EnforceAtLeastEditorInCourse
    @Operation(summary = "Delete a relation")
    @ApiResponse(responseCode = "200", description = "The relation was deleted. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The relation does not belong to the course.", content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    public ResponseEntity<Void> removeCompetencyRelation(@PathVariable long courseId, @PathVariable("relationId") long competencyRelationId) {
        log.info("REST request to remove a competency relation: {}", competencyRelationId);
        var relationCourses = competencyRelationRepository.findCoursesByRelationId(competencyRelationId).orElseThrow();

        checkCourseForCompetency(courseId, relationCourses.tailCourseId());
        checkCourseForCompetency(courseId, relationCourses.headCourseId());

        competencyRelationRepository.deleteRelation(competencyRelationId);

        return ResponseEntity.ok().build();
    }

    /**
     * POST courses/:courseId/course-competencies/:competencyId/competencies/generate-from-description
     * Generates a list of competencies from a given course description with IRIS.
     *
     * @param courseId the id of the current course
     * @param input    the course description and current competencies
     * @return the ResponseEntity with status 202 (Accepted)
     */
    @FeatureUsage(UserFeature.AI_COMPETENCY_GENERATION)
    @PostMapping("courses/{courseId}/course-competencies/generate-from-description")
    @EnforceAtLeastEditorInCourse
    @Operation(summary = "Generate competency suggestions from a course description", description = """
            Starts the generation with Iris. The suggestions arrive on the websocket topic \
            /user/topic/iris/competencies/{courseId}. currentCompetencies lists those that exist already, so that Iris does not \
            suggest them again.""")
    @ApiResponse(responseCode = "202", description = "The generation was started. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The course description is blank, or currentCompetencies contains null.", content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    @ApiResponse(responseCode = "404", description = COURSE_NOT_FOUND, content = @Content)
    @ApiResponse(responseCode = "409", description = "Iris is disabled for the course.", content = @Content)
    public ResponseEntity<Void> generateCompetenciesFromCourseDescription(@PathVariable Long courseId, @Valid @RequestBody CompetencyGenerationRequestDTO input) {
        var api = irisCompetencyApi.orElseThrow();
        var user = userRepository.getUserWithAuthorities();
        var course = courseRepository.findByIdElseThrow(courseId);
        var currentCompetencyDTOs = Optional.ofNullable(input.currentCompetencies()).orElse(List.of());
        if (currentCompetencyDTOs.stream().anyMatch(Objects::isNull)) {
            throw new BadRequestAlertException("currentCompetencies must not contain null elements", ENTITY_NAME, "nullCurrentCompetency");
        }
        var currentCompetencies = currentCompetencyDTOs.stream()
                .map(competency -> new IrisCompetencyRecommendationDTO(competency.title(), competency.description(), competency.taxonomy())).toList();

        // Start the Iris competency generation pipeline for the given course.
        // Updates are sent async over /topic/iris/competencies/{courseId} with payload {runState, error, result}.
        api.executeCompetencyExtractionPipeline(user, course, input.courseDescription(), currentCompetencies);

        return ResponseEntity.accepted().build();
    }

    /**
     * PATCH courses/:courseId/course-competencies/relations/:competencyRelationId update a relation type of an existing relation
     *
     * @param courseId                          the id of the course to which the competencies belong
     * @param competencyRelationId              the id of the competency relation to update
     * @param updateCourseCompetencyRelationDTO the new relation type
     * @return the ResponseEntity with status 200 (OK)
     */
    @PatchMapping("courses/{courseId}/course-competencies/relations/{relationId}")
    @EnforceAtLeastEditorInCourse
    @AllowedScopes(AgentScope.COMPETENCIES_WRITE)
    @Operation(summary = "Change the type of a relation", description = "Changes the relation type of an existing relation. To change tail or head, create a new relation.")
    @ApiResponse(responseCode = "204", description = "The relation was updated. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The relation does not belong to the course, or the relation type is not supported.", content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN_WITH_SCOPE, content = @Content)
    @ApiResponse(responseCode = "404", description = "The relation or the course does not exist.", content = @Content)
    public ResponseEntity<Void> updateCompetencyRelation(@PathVariable long courseId, @PathVariable("relationId") long competencyRelationId,
            @RequestBody @Valid UpdateCourseCompetencyRelationDTO updateCourseCompetencyRelationDTO) {
        log.info("REST request to update a competency relation: {}", competencyRelationId);
        courseCompetencyService.updateCourseCompetencyRelation(courseId, competencyRelationId, updateCourseCompetencyRelationDTO);
        return ResponseEntity.noContent().build();
    }

    /**
     * GET exercises/:exerciseId/contributions : Gets the competency contributions for the given exercise
     *
     * @param exerciseId the id of the exercise for which to get the contributions
     * @return the ResponseEntity with status 200 (OK) and with body the competency contributions
     */
    @FeatureUsage(UserFeature.COMPETENCY_PROGRESS)
    @GetMapping("exercises/{exerciseId}/contributions")
    @EnforceAtLeastStudentInExercise
    @Operation(summary = "List the competencies an exercise contributes to", description = "Each entry carries the weight of the exercise and the caller's own mastery of the competency.")
    @ApiResponse(responseCode = "200", description = "The contributions")
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    public ResponseEntity<List<CompetencyContributionDTO>> getCompetencyContributionsForExercise(@PathVariable long exerciseId) {
        log.debug("REST request to get competency contributions for exercise: {}", exerciseId);
        final var competencyContributions = courseCompetencyService.getCompetencyContributionsForExercise(exerciseId, userRepository.getCurrentUserLogin());

        return ResponseEntity.ok(competencyContributions);
    }

    /**
     * GET lecture-units/:lectureUnitId/contributions : Gets the competency contributions for the given lecture unit
     *
     * @param lectureUnitId the id of the lecture unit for which to get the contributions
     * @return the ResponseEntity with status 200 (OK) and with body the competency contributions
     */
    @FeatureUsage(UserFeature.COMPETENCY_PROGRESS)
    @GetMapping("lecture-units/{lectureUnitId}/contributions")
    @EnforceAtLeastStudentInLectureUnit
    @Operation(summary = "List the competencies a lecture unit contributes to", description = "Each entry carries the weight of the lecture unit and the caller's own mastery of the competency.")
    @ApiResponse(responseCode = "200", description = "The contributions")
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    public ResponseEntity<List<CompetencyContributionDTO>> getCompetencyContributionsForLectureUnit(@PathVariable long lectureUnitId) {
        log.debug("REST request to get competency contributions for lecture unit: {}", lectureUnitId);
        final var competencyContributions = courseCompetencyService.getCompetencyContributionsForLectureUnit(lectureUnitId, userRepository.getCurrentUserLogin());

        return ResponseEntity.ok(competencyContributions);
    }

    /**
     * Checks if the course competency matches the course.
     *
     * @param courseId   The requested course ID
     * @param competency The course competency to be accessed by the user
     */
    private void checkCourseForCompetency(long courseId, @NonNull CourseCompetency competency) {
        if (competency.getCourse() == null) {
            throw new BadRequestAlertException("A course competency must belong to a course", ENTITY_NAME, "courseCompetencyNoCourse");
        }
        checkCourseForCompetency(courseId, competency.getCourse().getId());
    }

    private void checkCourseForCompetency(long courseId, long courseIdOfCompetency) {
        if (courseIdOfCompetency != courseId) {
            throw new BadRequestAlertException("The course competency does not belong to the correct course", ENTITY_NAME, "courseCompetencyWrongCourse");
        }
    }
}
