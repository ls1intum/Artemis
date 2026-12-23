package de.tum.cit.aet.artemis.atlas.service.learningpath;

import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyLectureUnitLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyProgress;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.domain.competency.LearningPath;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyGraphEdgeDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathAverageProgressDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathCompetencyGraphDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathHealthDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathInformationDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationOverviewDTO;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyProgressRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyRelationRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyRepository;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.repository.LearningPathRepository;
import de.tum.cit.aet.artemis.atlas.service.competency.CompetencyProgressService;
import de.tum.cit.aet.artemis.atlas.service.profile.CourseLearnerProfileService;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.dto.SearchResultPageDTO;
import de.tum.cit.aet.artemis.core.dto.pageablesearch.SearchTermPageableSearchDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.util.PageUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitRepositoryApi;
import de.tum.cit.aet.artemis.lecture.config.LectureApiNotPresentException;
import de.tum.cit.aet.artemis.lecture.domain.ExerciseUnit;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnitCompletion;

/**
 * Service Implementation for managing Learning Paths.
 * <p>
 * This includes
 * <ul>
 * <li>the generation of learning paths in courses,</li>
 * <li>performing pageable searches for learning paths,</li>
 * <li>performing health status checks,</li>
 * <li>and retrieval of ngx graph representations.</li>
 * </ul>
 */
@Conditional(AtlasEnabled.class)
@Lazy
@Service
public class LearningPathService {

    private static final Logger log = LoggerFactory.getLogger(LearningPathService.class);

    private final UserRepository userRepository;

    private final LearningPathRepository learningPathRepository;

    private final LearningPathRepositoryService learningPathRepositoryService;

    private final CompetencyProgressRepository competencyProgressRepository;

    private final LearningPathNavigationService learningPathNavigationService;

    private final CourseRepository courseRepository;

    private final CompetencyRepository competencyRepository;

    private final CompetencyRelationRepository competencyRelationRepository;

    private final Optional<LectureUnitRepositoryApi> lectureUnitRepositoryApi;

    private final StudentParticipationRepository studentParticipationRepository;

    private final CourseCompetencyRepository courseCompetencyRepository;

    private final CourseLearnerProfileService courseLearnerProfileService;

    public LearningPathService(UserRepository userRepository, LearningPathRepository learningPathRepository, LearningPathRepositoryService learningPathRepositoryService,
            CompetencyProgressRepository competencyProgressRepository, LearningPathNavigationService learningPathNavigationService, CourseRepository courseRepository,
            CompetencyRepository competencyRepository, CompetencyRelationRepository competencyRelationRepository, Optional<LectureUnitRepositoryApi> lectureUnitRepositoryApi,
            StudentParticipationRepository studentParticipationRepository, CourseCompetencyRepository courseCompetencyRepository,
            CourseLearnerProfileService courseLearnerProfileService) {
        this.userRepository = userRepository;
        this.learningPathRepository = learningPathRepository;
        this.learningPathRepositoryService = learningPathRepositoryService;
        this.competencyProgressRepository = competencyProgressRepository;
        this.learningPathNavigationService = learningPathNavigationService;
        this.courseRepository = courseRepository;
        this.competencyRepository = competencyRepository;
        this.competencyRelationRepository = competencyRelationRepository;
        this.lectureUnitRepositoryApi = lectureUnitRepositoryApi;
        this.studentParticipationRepository = studentParticipationRepository;
        this.courseCompetencyRepository = courseCompetencyRepository;
        this.courseLearnerProfileService = courseLearnerProfileService;
    }

    /**
     * Enable learning paths for the course and generate learning paths for all students enrolled in the course
     *
     * @param course course the learning paths are created for
     */
    public void enableLearningPathsForCourse(@NonNull Course course) {
        course.setLearningPathsEnabled(true);
        Set<User> students = userRepository.getStudentsWithAuthorities(course);
        courseLearnerProfileService.createCourseLearnerProfiles(course, students);
        generateLearningPaths(course, students);
        courseRepository.save(course);
        log.debug("Enabled learning paths for course (id={})", course.getId());
    }

    /**
     * Generate learning paths for all students enrolled in the course
     *
     * @param course course the learning paths are created for
     */
    public void generateLearningPaths(@NonNull Course course) {
        Set<User> students = userRepository.getStudentsWithAuthorities(course);
        courseLearnerProfileService.createCourseLearnerProfiles(course, students);
        generateLearningPaths(course, students);
    }

    /**
     * Generate learning paths for all students enrolled in the course
     *
     * @param course   course the learning paths are created for
     * @param students students for which the learning paths are generated with eager loaded learner profiles
     */
    public void generateLearningPaths(@NonNull Course course, Set<User> students) {
        students.forEach(student -> generateLearningPathForUser(course, student));
        log.debug("Successfully created learning paths for all {} students in course (id={})", students.size(), course.getId());
    }

    /**
     * Generate learning path for the user in the course if the learning path is not present
     *
     * @param course course that defines the learning path
     * @param user   student for which the learning path is generated
     * @return the learning path of the user
     */
    public LearningPath generateLearningPathForUser(@NonNull Course course, @NonNull User user) {
        var existingLearningPath = learningPathRepository.findByCourseIdAndUserId(course.getId(), user.getId());
        // the learning path has not to be generated if it already exits
        if (existingLearningPath.isPresent()) {
            return existingLearningPath.get();
        }
        LearningPath lpToCreate = new LearningPath();
        lpToCreate.setUser(user);
        lpToCreate.setCourse(course);
        lpToCreate.addCompetencies(course.getCompetencies());
        lpToCreate.addCompetencies(course.getPrerequisites());
        var persistedLearningPath = learningPathRepository.save(lpToCreate);
        log.debug("Created LearningPath (id={}) for user (id={}) in course (id={})", persistedLearningPath.getId(), user.getId(), course.getId());
        updateLearningPathProgress(persistedLearningPath);
        return persistedLearningPath;
    }

    /**
     * Search for all learning paths fitting a {@link SearchTermPageableSearchDTO search query}. The result is paged.
     *
     * @param search   the search query defining the search term and the size of the returned page
     * @param courseId the id of the course the learning paths are linked to
     * @return A wrapper object containing a list of all found learning paths and the total number of pages
     */
    public SearchResultPageDTO<LearningPathInformationDTO> getAllOfCourseOnPageWithSize(@NonNull SearchTermPageableSearchDTO<String> search, long courseId) {
        final var pageable = PageUtil.createDefaultPageRequest(search, PageUtil.ColumnMapping.LEARNING_PATH);
        final var searchTerm = search.getSearchTerm();
        var page = learningPathRepository.findInformationByLoginOrNameInCourse(searchTerm, courseId, pageable);
        return new SearchResultPageDTO<>(page.getContent(), page.getTotalPages());
    }

    /**
     * Updates progress of the learning path specified by course and user id.
     *
     * @param courseId id of the course the learning path is linked to
     * @param userId   id of the user the learning path is linked to
     */
    public void updateLearningPathProgress(long courseId, long userId) {
        final var learningPath = learningPathRepositoryService.findWithEagerCompetenciesByCourseIdAndUserId(courseId, userId);
        learningPath.ifPresent(this::updateLearningPathProgress);
    }

    /**
     * Updates progress of the given learning path. Competencies of the learning path must be loaded eagerly.
     *
     * @param learningPath learning path that is updated
     */
    private void updateLearningPathProgress(@NonNull LearningPath learningPath) {
        final var userId = learningPath.getUser().getId();
        final var competencyIds = learningPath.getCompetencies().stream().map(CourseCompetency::getId).collect(Collectors.toSet());
        final var competencyProgresses = competencyProgressRepository.findAllByCompetencyIdsAndUserId(competencyIds, userId);

        final float completed = competencyProgresses.stream().filter(CompetencyProgressService::isMastered).count();
        final var numberOfCompetencies = learningPath.getCompetencies().size();
        if (numberOfCompetencies == 0) {
            learningPath.setProgress(0);
        }
        else {
            learningPath.setProgress(Math.round(completed * 100 / numberOfCompetencies));
        }
        learningPathRepository.save(learningPath);
        log.debug("Updated LearningPath (id={}) for user (id={})", learningPath.getId(), userId);
    }

    /**
     * Calculate the average learning path progress for all enrolled students in a course
     *
     * @param courseId the id of the course
     * @return the average progress as a double (0.0 to 100.0)
     */
    public LearningPathAverageProgressDTO getAverageProgressForCourse(long courseId) {
        var totals = learningPathRepository.findProgressTotalsForEnrolledStudents(courseId);
        double average = totals.totalStudents() == 0 ? 0.0 : (double) totals.totalProgress() / totals.totalStudents();
        return new LearningPathAverageProgressDTO(courseId, Math.round(average * 100.0) / 100.0, totals.totalStudents());
    }

    /**
     * Get the learning path for the current user in the given course.
     *
     * @param courseId the id of the course
     * @return the learning path of the current user
     */
    public LearningPathDTO getLearningPathForCurrentUser(long courseId) {
        final var currentUser = userRepository.getUser();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(courseId, currentUser.getId());
        return LearningPathDTO.of(learningPath);
    }

    /**
     * Generate a learning path for the current user in the given course.
     *
     * @param courseId the id of the course
     * @return the generated learning path
     */
    public LearningPathDTO generateLearningPathForCurrentUser(long courseId) {
        final var currentUser = userRepository.getUser();
        final var course = courseRepository.findWithEagerCompetenciesAndPrerequisitesByIdElseThrow(courseId);
        if (learningPathRepository.findByCourseIdAndUserId(courseId, currentUser.getId()).isPresent()) {
            throw new ConflictException("Learning path already exists.", "LearningPath", "learningPathAlreadyExists");
        }
        final var learningPath = generateLearningPathForUser(course, currentUser);
        return LearningPathDTO.of(learningPath);
    }

    /**
     * Start the learning path for the current user
     *
     * @param learningPathId the id of the learning path
     */
    public void startLearningPathForCurrentUser(long learningPathId) {
        final var learningPath = learningPathRepository.findWithEagerUserByIdElseThrow(learningPathId);
        final var currentUser = userRepository.getUser();
        if (!learningPath.getUser().equals(currentUser)) {
            throw new AccessForbiddenException("You are not allowed to start this learning path.");
        }
        else if (learningPath.isStartedByStudent()) {
            throw new ConflictException("Learning path already started.", "LearningPath", "learningPathAlreadyStarted");
        }
        learningPath.setStartedByStudent(true);
        learningPathRepository.save(learningPath);
    }

    /**
     * Gets the health status of learning paths for the given course.
     *
     * @param course the course for which the health status should be generated
     * @return dto containing the health status and additional information (missing learning paths) if needed
     */
    public LearningPathHealthDTO getHealthStatusForCourse(@NonNull Course course) {
        Set<LearningPathHealthDTO.HealthStatus> status = new HashSet<>();
        Long numberOfMissingLearningPaths = checkMissingLearningPaths(course, status);
        checkNoCompetencies(course, status);
        checkNoRelations(course, status);

        return new LearningPathHealthDTO(status, numberOfMissingLearningPaths);
    }

    private Long checkMissingLearningPaths(@NonNull Course course, @NonNull Set<LearningPathHealthDTO.HealthStatus> status) {
        long numberOfStudents = userRepository.countByCourseIdAndRole(course.getId(), CourseRole.STUDENT);
        long numberOfLearningPaths = learningPathRepository.countLearningPathsOfEnrolledStudentsInCourse(course.getId());
        Long numberOfMissingLearningPaths = numberOfStudents - numberOfLearningPaths;

        if (numberOfMissingLearningPaths != 0) {
            status.add(LearningPathHealthDTO.HealthStatus.MISSING);
        }
        else {
            numberOfMissingLearningPaths = null;
        }

        return numberOfMissingLearningPaths;
    }

    private void checkNoCompetencies(@NonNull Course course, @NonNull Set<LearningPathHealthDTO.HealthStatus> status) {
        if (competencyRepository.countByCourseId(course.getId()) == 0) {
            status.add(LearningPathHealthDTO.HealthStatus.NO_COMPETENCIES);
        }
    }

    private void checkNoRelations(@NonNull Course course, @NonNull Set<LearningPathHealthDTO.HealthStatus> status) {
        if (competencyRelationRepository.countByCourseId(course.getId()) == 0) {
            status.add(LearningPathHealthDTO.HealthStatus.NO_RELATIONS);
        }
    }

    /**
     * Generates the graph for the authorized learning path's course, including prerequisites.
     *
     * @param courseId the course of the learning path
     * @param userId   the user whose progress should be displayed
     * @return the competency graph with individual mastery percentages
     */
    public LearningPathCompetencyGraphDTO generateLearningPathCompetencyGraph(long courseId, long userId) {
        return new LearningPathCompetencyGraphDTO(courseCompetencyRepository.findStudentGraphNodes(courseId, userId), getGraphEdges(courseId));
    }

    /**
     * Generates the graph with average mastery for each competency in a course.
     *
     * @param courseId the course to summarize
     * @return the competency graph with average mastery
     */
    public LearningPathCompetencyGraphDTO generateLearningPathCompetencyInstructorGraph(long courseId) {
        return new LearningPathCompetencyGraphDTO(courseCompetencyRepository.findInstructorGraphNodes(courseId), getGraphEdges(courseId));
    }

    private Set<CompetencyGraphEdgeDTO> getGraphEdges(long courseId) {
        return competencyRelationRepository.findRelationDTOsByCourseId(courseId).stream().map(CompetencyGraphEdgeDTO::of).collect(Collectors.toSet());
    }

    /**
     * Get the navigation overview for a given learning path.
     *
     * @param learningPathId the id of the learning path
     * @return the navigation overview
     */
    public LearningPathNavigationOverviewDTO getLearningPathNavigationOverview(long learningPathId) {
        var learningPath = findWithCompetenciesAndReleasedLearningObjectsAndCompletedUsersById(learningPathId);
        if (!userRepository.getUser().equals(learningPath.getUser())) {
            throw new AccessForbiddenException("You are not allowed to access this learning path");
        }
        return learningPathNavigationService.getNavigationOverview(learningPath);
    }

    /**
     * Finds a learning path by its id and eagerly fetches the competencies, linked and released lecture units and exercises, and the corresponding domain objects storing the
     * progress of the connected user.
     * <p>
     * As Spring Boot 3 doesn't support conditional JOIN FETCH statements, we have to retrieve the data manually.
     *
     * @param learningPathId the id of the learning path to fetch
     * @return the learning path with fetched data
     */
    public LearningPath findWithCompetenciesAndReleasedLearningObjectsAndCompletedUsersById(long learningPathId) {
        LearningPath learningPath = learningPathRepositoryService.findWithCompetenciesAndLectureUnitsAndExercisesByIdElseThrow(learningPathId);
        // The navigation reads the per-course profile, and a path can be older than the profile, so make sure one
        // exists. Creating it is idempotent: an existing profile is returned rather than replaced.
        courseLearnerProfileService.createCourseLearnerProfile(learningPath.getCourse(), learningPath.getUser());

        // Remove exercises that are not visible to students
        learningPath.getCompetencies().forEach(competency -> competency
                .setExerciseLinks(competency.getExerciseLinks().stream().filter(exerciseLink -> exerciseLink.getExercise().isVisibleToStudents()).collect(Collectors.toSet())));
        // Remove unreleased lecture units as well as exercise units, since they are already retrieved as exercises
        learningPath.getCompetencies()
                .forEach(competency -> competency.setLectureUnitLinks(competency.getLectureUnitLinks().stream()
                        .filter(lectureUnitLink -> !(lectureUnitLink.getLectureUnit() instanceof ExerciseUnit) && lectureUnitLink.getLectureUnit().isVisibleToStudents())
                        .collect(Collectors.toSet())));

        LectureUnitRepositoryApi api = lectureUnitRepositoryApi.orElseThrow(() -> new LectureApiNotPresentException(LectureUnitRepositoryApi.class));
        Long userId = learningPath.getUser().getId();
        Set<Long> competencyIds = learningPath.getCompetencies().stream().map(CourseCompetency::getId).collect(Collectors.toSet());
        Map<Long, CompetencyProgress> competencyProgresses = competencyProgressRepository.findAllByCompetencyIdsAndUserId(competencyIds, userId).stream()
                .collect(Collectors.toMap(progress -> progress.getCompetency().getId(), cp -> cp));
        Set<LectureUnit> lectureUnits = learningPath.getCompetencies().stream()
                .flatMap(competency -> competency.getLectureUnitLinks().stream().map(CompetencyLectureUnitLink::getLectureUnit)).collect(Collectors.toSet());
        Map<Long, LectureUnitCompletion> completions = api.findByLectureUnitsAndUserId(lectureUnits, userId).stream()
                .collect(Collectors.toMap(completion -> completion.getLectureUnit().getId(), cp -> cp));
        Set<Long> exerciseIds = learningPath.getCompetencies().stream().flatMap(competency -> competency.getExerciseLinks().stream())
                .map(exerciseLink -> exerciseLink.getExercise().getId()).collect(Collectors.toSet());
        // A student can have more than one participation per exercise, e.g. a graded one and a practice one after the due date
        Map<Long, Set<StudentParticipation>> studentParticipations = studentParticipationRepository.findDistinctAllByExerciseIdInAndStudentId(exerciseIds, userId).stream()
                .collect(Collectors.groupingBy(participation -> participation.getExercise().getId(), Collectors.toSet()));
        learningPath.getCompetencies().forEach(competency -> {
            if (competencyProgresses.containsKey(competency.getId())) {
                competency.setUserProgress(Set.of(competencyProgresses.get(competency.getId())));
            }
            else {
                competency.setUserProgress(Set.of());
            }
            competency.getLectureUnitLinks().stream().map(CompetencyLectureUnitLink::getLectureUnit).forEach(lectureUnit -> {
                if (completions.containsKey(lectureUnit.getId())) {
                    lectureUnit.setCompletedUsers(Set.of(completions.get(lectureUnit.getId())));
                }
                else {
                    lectureUnit.setCompletedUsers(Set.of());
                }
            });
            competency.getExerciseLinks().stream().map(CompetencyExerciseLink::getExercise).forEach(exercise -> {
                exercise.setStudentParticipations(studentParticipations.getOrDefault(exercise.getId(), Set.of()));
            });
        });

        return learningPath;
    }
}
