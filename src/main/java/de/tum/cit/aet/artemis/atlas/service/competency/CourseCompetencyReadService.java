package de.tum.cit.aet.artemis.atlas.service.competency;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.domain.competency.Prerequisite;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyExerciseLinkResponseDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyLectureUnitLinkResponseDTO;
import de.tum.cit.aet.artemis.atlas.dto.CourseCompetencyOverviewDTO;
import de.tum.cit.aet.artemis.atlas.dto.CourseCompetencyResponseDTO;
import de.tum.cit.aet.artemis.atlas.dto.LinkedExerciseDTO;
import de.tum.cit.aet.artemis.atlas.dto.LinkedLectureUnitDTO;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyExerciseLinkRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyLectureUnitLinkRepository;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.core.dto.SearchResultPageDTO;
import de.tum.cit.aet.artemis.core.dto.pageablesearch.CompetencyPageableSearchDTO;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.util.PageUtil;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseCategoryDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseTeamAssignmentDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.lti.api.LtiApi;

/**
 * Reads competencies and prerequisites for display. It works on projections, while {@link CourseCompetencyService} changes the entities.
 */
@Conditional(AtlasEnabled.class)
@Lazy
@Service
public class CourseCompetencyReadService {

    private static final Set<Class<? extends CourseCompetency>> ALL_TYPES = Set.of(Competency.class, Prerequisite.class);

    private final CourseCompetencyRepository courseCompetencyRepository;

    private final CompetencyExerciseLinkRepository competencyExerciseLinkRepository;

    private final CompetencyLectureUnitLinkRepository competencyLectureUnitLinkRepository;

    private final ExerciseRepository exerciseRepository;

    private final TeamRepository teamRepository;

    private final AuthorizationCheckService authCheckService;

    private final Optional<LtiApi> ltiApi;

    public CourseCompetencyReadService(CourseCompetencyRepository courseCompetencyRepository, CompetencyExerciseLinkRepository competencyExerciseLinkRepository,
            CompetencyLectureUnitLinkRepository competencyLectureUnitLinkRepository, ExerciseRepository exerciseRepository, TeamRepository teamRepository,
            AuthorizationCheckService authCheckService, Optional<LtiApi> ltiApi) {
        this.courseCompetencyRepository = courseCompetencyRepository;
        this.competencyExerciseLinkRepository = competencyExerciseLinkRepository;
        this.competencyLectureUnitLinkRepository = competencyLectureUnitLinkRepository;
        this.exerciseRepository = exerciseRepository;
        this.teamRepository = teamRepository;
        this.authCheckService = authCheckService;
        this.ltiApi = ltiApi;
    }

    /**
     * @param courseId   the course of the competencies and prerequisites
     * @param userId     the user whose progress is included
     * @param onlyLinked whether to leave out those that are not linked to any exercise or lecture unit
     * @return the competencies and prerequisites, ordered by id
     */
    public List<CourseCompetencyResponseDTO> findCourseCompetenciesWithProgress(long courseId, long userId, boolean onlyLinked) {
        return findWithProgress(courseId, ALL_TYPES, userId, onlyLinked);
    }

    /**
     * @param courseId the course of the competencies
     * @param type     the kind of course competency to read
     * @param userId   the user whose progress is included
     * @return the competencies of the given kind, ordered by id
     */
    public List<CourseCompetencyResponseDTO> findWithProgress(long courseId, Class<? extends CourseCompetency> type, long userId) {
        return findWithProgress(courseId, Set.of(type), userId, false);
    }

    private List<CourseCompetencyResponseDTO> findWithProgress(long courseId, Set<Class<? extends CourseCompetency>> types, long userId, boolean onlyLinked) {
        return courseCompetencyRepository.findOverviewsWithProgress(courseId, types, userId, onlyLinked).stream().map(CourseCompetencyOverviewDTO::toResponse).toList();
    }

    /**
     * @param competencyId the competency or prerequisite to read
     * @param userId       the user whose progress is included
     * @return the competency or prerequisite with its course, if it exists
     */
    public Optional<CourseCompetencyOverviewDTO> findOverviewWithProgress(long competencyId, long userId) {
        return courseCompetencyRepository.findOverviewWithProgress(competencyId, ALL_TYPES, userId);
    }

    /**
     * @param competencyId the competency to read
     * @param type         the kind that the competency has to be of
     * @param userId       the user whose progress is included
     * @return the competency with its course, if it exists and is of the given kind
     */
    public Optional<CourseCompetencyOverviewDTO> findOverviewWithProgress(long competencyId, Class<? extends CourseCompetency> type, long userId) {
        return courseCompetencyRepository.findOverviewWithProgress(competencyId, Set.of(type), userId);
    }

    /**
     * Search for all course competencies fitting a {@link CompetencyPageableSearchDTO search query}. The result is paged.
     *
     * @param search The search query defining the search terms and the size of the returned page
     * @param user   The user for whom to fetch the competencies
     * @return A wrapper object containing a list of all found competencies and the total number of pages
     */
    public SearchResultPageDTO<CourseCompetencyResponseDTO> getOnPageWithSizeForImport(CompetencyPageableSearchDTO search, User user) {
        final var pageable = PageUtil.createDefaultPageRequest(search, PageUtil.ColumnMapping.COMPETENCY);
        final String title = StringUtils.isEmpty(search.getTitle()) ? null : search.getTitle();
        final String description = StringUtils.isEmpty(search.getDescription()) ? null : search.getDescription();
        final String courseTitle = StringUtils.isEmpty(search.getCourseTitle()) ? null : search.getCourseTitle();
        final String semester = StringUtils.isEmpty(search.getSemester()) ? null : search.getSemester();

        var competencyPage = courseCompetencyRepository.findForImportAndUserHasAccessToCourse(title, description, courseTitle, semester, user.getId(),
                authCheckService.isCurrentUserAdminAccessEnabled(), pageable);
        return new SearchResultPageDTO<>(competencyPage.getContent().stream().map(CourseCompetencyOverviewDTO::toResponseWithCourse).toList(), competencyPage.getTotalPages());
    }

    /**
     * Adds the linked exercises and lecture units to a competency, as far as the user may see them.
     *
     * @param competency the competency to complete
     * @param user       the user who requests the competency
     * @return the competency in the form in which the client receives it
     */
    public CourseCompetencyResponseDTO addVisibleLearningObjects(CourseCompetencyOverviewDTO competency, User user) {
        return competency.toResponseWithLearningObjects(findVisibleExercises(competency.id(), user), findVisibleLectureUnits(competency.id(), user));
    }

    private List<CompetencyLectureUnitLinkResponseDTO> findVisibleLectureUnits(long competencyId, User user) {
        var lectureUnits = competencyLectureUnitLinkRepository.findLinkedLectureUnits(competencyId, user.getId());
        var access = determineAccess(lectureUnits.stream().map(LinkedLectureUnitDTO::courseId).collect(Collectors.toSet()), user);
        return lectureUnits.stream().filter(unit -> access.canSee(unit.courseId(), unit.isVisibleToStudents())).map(LinkedLectureUnitDTO::toResponse).toList();
    }

    private List<CompetencyExerciseLinkResponseDTO> findVisibleExercises(long competencyId, User user) {
        var linkedExercises = competencyExerciseLinkRepository.findLinkedExercises(competencyId);
        var access = determineAccess(linkedExercises.stream().map(LinkedExerciseDTO::courseId).collect(Collectors.toSet()), user);
        var isLaunched = findLaunchedExercises(linkedExercises, access, user);
        var exercises = linkedExercises.stream().filter(exercise -> access.canSee(exercise.courseId(), exercise.isVisibleToStudents())).filter(isLaunched).toList();
        if (exercises.isEmpty()) {
            return List.of();
        }

        var exerciseIds = exercises.stream().map(LinkedExerciseDTO::id).collect(Collectors.toSet());
        Map<Long, Set<String>> categories = exerciseRepository.findCategoriesForCourseOverview(exerciseIds).stream()
                .collect(Collectors.groupingBy(ExerciseCategoryDTO::exerciseId, Collectors.mapping(ExerciseCategoryDTO::category, Collectors.toSet())));
        var teamExerciseIds = exercises.stream().filter(LinkedExerciseDTO::isTeamMode).map(LinkedExerciseDTO::id).toList();
        Map<Long, Long> assignedTeamIds = teamExerciseIds.isEmpty() ? Map.of()
                : teamRepository.findAssignmentsForCourseOverview(teamExerciseIds, user.getId()).stream()
                        .collect(Collectors.toMap(ExerciseTeamAssignmentDTO::exerciseId, ExerciseTeamAssignmentDTO::teamId));
        return exercises.stream().map(exercise -> exercise.toResponse(categories.getOrDefault(exercise.id(), Set.of()), assignedTeamIds.get(exercise.id()))).toList();
    }

    /**
     * Students in online courses only see exercises that they launched through LTI, otherwise the result cannot be reported later on.
     */
    private Predicate<LinkedExerciseDTO> findLaunchedExercises(List<LinkedExerciseDTO> exercises, CourseAccess access, User user) {
        Predicate<LinkedExerciseDTO> needsLaunch = exercise -> Boolean.TRUE.equals(exercise.onlineCourse()) && !access.tutorCourseIds().contains(exercise.courseId());
        var exerciseIds = exercises.stream().filter(needsLaunch).map(LinkedExerciseDTO::id).collect(Collectors.toSet());
        Set<Long> launchedIds = exerciseIds.isEmpty() ? Set.of() : ltiApi.map(api -> api.findLaunchedExerciseIds(user.getId(), exerciseIds)).orElse(Set.of());
        return needsLaunch.negate().or(exercise -> launchedIds.contains(exercise.id()));
    }

    private CourseAccess determineAccess(Set<Long> courseIds, User user) {
        var tutorCourseIds = courseIds.stream().filter(courseId -> authCheckService.isAtLeastTeachingAssistantInCourse(courseId, user)).collect(Collectors.toSet());
        var studentCourseIds = courseIds.stream().filter(courseId -> !tutorCourseIds.contains(courseId) && authCheckService.isAtLeastStudentInCourse(courseId, user))
                .collect(Collectors.toSet());
        return new CourseAccess(tutorCourseIds, studentCourseIds);
    }

    /** Tutors see every learning object of their course, students only the released ones. */
    private record CourseAccess(Set<Long> tutorCourseIds, Set<Long> studentCourseIds) {

        boolean canSee(long courseId, boolean visibleToStudents) {
            return tutorCourseIds.contains(courseId) || studentCourseIds.contains(courseId) && visibleToStudents;
        }
    }
}
