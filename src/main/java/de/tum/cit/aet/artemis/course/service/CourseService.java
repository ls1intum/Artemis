package de.tum.cit.aet.artemis.course.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.ws.rs.BadRequestException;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.api.CompetencyApi;
import de.tum.cit.aet.artemis.atlas.api.PrerequisitesApi;
import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.dto.SearchResultPageDTO;
import de.tum.cit.aet.artemis.core.dto.pageablesearch.SearchTermPageableSearchDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.util.PageUtil;
import de.tum.cit.aet.artemis.core.util.TimeLogUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseRelation;
import de.tum.cit.aet.artemis.course.dto.CourseDropdownDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForImportDTO;
import de.tum.cit.aet.artemis.course.dto.CourseImportCandidateDTO;
import de.tum.cit.aet.artemis.course.dto.CourseLinksDTO;
import de.tum.cit.aet.artemis.course.dto.CourseWithIdDTO;
import de.tum.cit.aet.artemis.course.repository.CourseLinkRepository;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exam.api.ExamRepositoryApi;
import de.tum.cit.aet.artemis.exam.api.ExerciseGroupApi;
import de.tum.cit.aet.artemis.exam.config.ExamApiNotPresentException;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.dto.DashboardExerciseRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.DashboardParticipationRowDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseScoringRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.service.DashboardExerciseMapper;
import de.tum.cit.aet.artemis.exercise.service.ExerciseService;
import de.tum.cit.aet.artemis.lecture.api.LectureApi;
import de.tum.cit.aet.artemis.plagiarism.api.PlagiarismCaseApi;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.tutorialgroup.api.TutorialGroupApi;

/**
 * Service Implementation for managing Course.
 */
@Profile(PROFILE_CORE)
@Service
@Lazy
public class CourseService {

    private static final Logger log = LoggerFactory.getLogger(CourseService.class);

    private final ExerciseService exerciseService;

    private final AuthorizationCheckService authCheckService;

    private final Optional<ExerciseGroupApi> exerciseGroupApi;

    private final CourseRepository courseRepository;

    private final CourseLinkRepository courseLinkRepository;

    private final CourseLinkService courseLinkService;

    private final StudentParticipationRepository studentParticipationRepository;

    private final ExerciseScoringRepository exerciseScoringRepository;

    public CourseService(Optional<LectureApi> ignoredLectureApi, CourseRepository courseRepository, ExerciseService exerciseService, AuthorizationCheckService authCheckService,
            Optional<CompetencyApi> ignoredCompetencyApi, Optional<ExamRepositoryApi> ignoredExamRepositoryApi, Optional<ExerciseGroupApi> exerciseGroupApi,
            StudentParticipationRepository studentParticipationRepository, ExerciseScoringRepository exerciseScoringRepository, Optional<TutorialGroupApi> ignoredTutorialGroupApi,
            Optional<PlagiarismCaseApi> ignoredPlagiarismCaseApi, Optional<PrerequisitesApi> ignoredPrerequisitesApi, CourseLinkService courseLinkService,
            CourseLinkRepository courseLinkRepository) {
        this.courseLinkService = courseLinkService;
        this.courseLinkRepository = courseLinkRepository;
        this.courseRepository = courseRepository;
        this.exerciseService = exerciseService;
        this.authCheckService = authCheckService;
        this.exerciseGroupApi = exerciseGroupApi;
        this.studentParticipationRepository = studentParticipationRepository;
        this.exerciseScoringRepository = exerciseScoringRepository;
    }

    /**
     * Search for the courses the user can import material from, fitting a {@link SearchTermPageableSearchDTO search query}. The result is paged. When the course
     * the material is imported into is given, the courses related to it come first and are marked: the previous instance, the other instances of its series, then its
     * test courses or its main course.
     *
     * @param search         The search query defining the search term and the size of the returned page
     * @param userId         The ID of the user searching for courses to import
     * @param targetCourseId The course the material is imported into, null if it is not known
     * @return A wrapper object containing a list of all found courses and the total number of pages
     * @throws AccessForbiddenException if the user is no editor of the target course
     */
    public SearchResultPageDTO<CourseForImportDTO> getCoursesForImport(final SearchTermPageableSearchDTO<String> search, long userId, @Nullable final Long targetCourseId) {
        final var pageable = PageUtil.createDefaultPageRequest(search, PageUtil.ColumnMapping.COURSE);

        CourseLinksDTO links = new CourseLinksDTO(null, null, null);
        if (targetCourseId != null) {
            Course targetCourse = courseRepository.findByIdElseThrow(targetCourseId);
            if (!authCheckService.isAtLeastEditorInCourse(targetCourseId)) {
                throw new AccessForbiddenException("course", targetCourseId);
            }
            links = courseLinkService.getLinks(targetCourse);
        }

        final var searchTerm = search.getSearchTerm();
        final Page<CourseImportCandidateDTO> coursePage;
        if (authCheckService.isCurrentUserAdminAccessEnabled()) {
            coursePage = courseLinkRepository.findByTitleRankedForImport(searchTerm, targetCourseId, links.previousCourseId(), links.seriesId(), links.mainCourseId(), pageable);
        }
        else {
            coursePage = courseLinkRepository.findByTitleInCoursesWhereInstructorOrEditor(searchTerm, userId, targetCourseId, links.previousCourseId(), links.seriesId(),
                    links.mainCourseId(), pageable);
        }
        final CourseLinksDTO targetLinks = links;
        var courses = coursePage.getContent().stream().map(course -> new CourseForImportDTO(course.id(), course.title(), course.shortName(), course.semester(), course.testCourse(),
                relationOf(course, targetCourseId, targetLinks))).toList();
        return new SearchResultPageDTO<>(courses, coursePage.getTotalPages());
    }

    private static CourseRelation relationOf(CourseImportCandidateDTO candidate, @Nullable Long targetCourseId, CourseLinksDTO targetLinks) {
        if (targetCourseId == null || targetCourseId.equals(candidate.id())) {
            return CourseRelation.OTHER;
        }
        if (Objects.equals(candidate.id(), targetLinks.previousCourseId())) {
            return CourseRelation.PREVIOUS_INSTANCE;
        }
        if (targetLinks.seriesId() != null && targetLinks.seriesId().equals(candidate.seriesId())) {
            return CourseRelation.SAME_SERIES;
        }
        if (targetCourseId.equals(candidate.mainCourseId())) {
            return CourseRelation.TEST_COURSE;
        }
        if (Objects.equals(candidate.id(), targetLinks.mainCourseId())) {
            return CourseRelation.MAIN_COURSE;
        }
        return CourseRelation.OTHER;
    }

    private void attachDashboardParticipations(Collection<Course> courses, long userId, Set<Long> staffCourseIds) {
        var exercises = courses.stream().flatMap(course -> course.getExercises().stream()).collect(Collectors.toMap(Exercise::getId, exercise -> exercise));
        var idsByMode = exercises.values().stream().collect(Collectors.groupingBy(Exercise::getMode, Collectors.mapping(Exercise::getId, Collectors.toSet())));
        List<DashboardParticipationRowDTO> rows = new ArrayList<>();
        if (idsByMode.containsKey(ExerciseMode.INDIVIDUAL)) {
            rows.addAll(studentParticipationRepository.findIndividualDashboardRows(userId, idsByMode.get(ExerciseMode.INDIVIDUAL)));
        }
        if (idsByMode.containsKey(ExerciseMode.TEAM)) {
            rows.addAll(studentParticipationRepository.findTeamDashboardRows(userId, idsByMode.get(ExerciseMode.TEAM)));
        }
        var participationsByExercise = DashboardExerciseMapper.groupByExercise(rows, exercises);
        // the exercises are also filtered for a user without any participation
        for (Course course : courses) {
            boolean isStudent = !staffCourseIds.contains(course.getId());
            for (Exercise exercise : course.getExercises()) {
                // add participation with submission and result to each exercise
                exerciseService.filterExerciseForCourseDashboard(exercise, participationsByExercise.get(exercise.getId()), isStudent);
                // remove sensitive information from the exercise for students
                if (isStudent) {
                    exercise.filterSensitiveInformation();
                }
            }
        }
    }

    /**
     * @param userId the current user
     * @return visible active courses with the labels and icons shown in the dropdown
     */
    public Set<CourseDropdownDTO> getCoursesForDropdown(long userId) {
        return courseRepository.findActiveForUser(userId, authCheckService.isCurrentUserAdminAccessEnabled(), ZonedDateTime.now(), CourseDropdownDTO.class);
    }

    /**
     * @param userId the current user
     * @return IDs of active courses for the user's notification subscriptions
     */
    public Set<CourseWithIdDTO> getCoursesForNotifications(long userId) {
        return courseRepository.findActiveForUser(userId, authCheckService.isCurrentUserAdminAccessEnabled(), ZonedDateTime.now(), CourseWithIdDTO.class);
    }

    /**
     * Gets the courses displayed on the consolidated dashboard, including their exercises. Active courses are visible
     * to every enrolled user; courses that have not started yet are additionally visible to their management users.
     *
     * @param user the user for whom dashboard visibility is evaluated
     * @return the dashboard courses including their exercises
     */
    public Set<Course> findAllForDashboardWithExercisesForUser(User user) {
        long start = System.nanoTime();
        var now = ZonedDateTime.now();

        // Management users must be able to prepare courses before their start date. Students continue to see only active courses.
        // Admins can manage every course, while non-admins only receive future courses in which they hold a management role.
        var userVisibleCourses = (authCheckService.isCurrentUserAdminAccessEnabled() ? courseRepository.findAllNotEnded(now).stream()
                : courseRepository.findAllForDashboardWhereUserHasAnyRole(user.getId(), now).stream()).filter(Objects::nonNull).collect(Collectors.toSet());

        if (log.isDebugEnabled()) {
            log.debug("Find user visible courses finished after {}", TimeLogUtil.formatDurationFrom(start));
        }
        long startFindAllExercises = System.nanoTime();
        var courseIds = userVisibleCourses.stream().map(DomainObject::getId).collect(Collectors.toSet());
        var staffCourseIds = userVisibleCourses.stream().filter(course -> authCheckService.isAtLeastTeachingAssistantInCourse(course, user)).map(Course::getId)
                .collect(Collectors.toSet());
        Map<Long, Set<Exercise>> exercisesByCourse = courseIds.isEmpty() ? Map.of()
                : exerciseScoringRepository.findDashboardExercises(courseIds, staffCourseIds, now).stream()
                        .collect(Collectors.groupingBy(DashboardExerciseRowDTO::courseId, Collectors.mapping(DashboardExerciseMapper::toDashboardExercise, Collectors.toSet())));

        if (log.isDebugEnabled()) {
            log.debug("Loaded dashboard exercises after {}", TimeLogUtil.formatDurationFrom(startFindAllExercises));
        }
        long startFilterAll = System.nanoTime();
        var courses = userVisibleCourses.stream().peek(course -> {
            var exercises = exercisesByCourse.getOrDefault(course.getId(), Set.of());
            exercises.forEach(exercise -> exercise.setCourse(course));
            course.setExercises(exercises);
            course.setExercises(exerciseService.filterExercisesForCourse(course, user, false));
            // we do not send actual lectures or exams to the client, not needed
            course.setLectures(Set.of());
            course.setExams(Set.of());
        }).collect(Collectors.toSet());

        var visibleExercises = courses.stream().flatMap(course -> course.getExercises().stream()).toList();
        exerciseService.setAssignedTeamIds(visibleExercises, user.getId());
        visibleExercises.stream().filter(QuizExercise.class::isInstance).forEach(Exercise::filterSensitiveInformation);

        if (log.isDebugEnabled()) {
            log.debug("all {} filterExercisesForCourse individually finished together after {}", courses.size(), TimeLogUtil.formatDurationFrom(startFilterAll));
            log.debug("Filter exercises, lectures, and exams finished after {}", TimeLogUtil.formatDurationFrom(start));
        }
        attachDashboardParticipations(courses, user.getId(), staffCourseIds);
        return courses;
    }

    /**
     * Gets a set of all online courses for a specific LTI platform registration, filtered by the instructor user.
     *
     * @param registrationId the registration ID of the LTI platform to filter courses.
     * @param user           the User object representing the instructor whose courses are to be fetched.
     * @return a set of {@link Course} objects where the user is an instructor, related to the specified LTI platform.
     */
    public Set<Course> findAllOnlineCoursesForPlatformForUser(String registrationId, User user) {
        return courseRepository.findOnlineCoursesWithRegistrationId(registrationId).stream().filter(course -> authCheckService.isInstructorInCourse(course, user))
                .collect(Collectors.toSet());
    }

    /**
     * If the exercise is part of an exam, retrieve the course through ExerciseGroup -> Exam -> Course.
     * Otherwise, the course is already set and the id can be used to retrieve the course from the database.
     *
     * @param exercise the Exercise for which the course is retrieved
     * @return the Course of the Exercise
     */
    public Course retrieveCourseOverExerciseGroupOrCourseId(Exercise exercise) {

        if (exercise.isExamExercise()) {
            ExerciseGroupApi api = exerciseGroupApi.orElseThrow(() -> new ExamApiNotPresentException(ExerciseGroupApi.class));
            ExerciseGroup exerciseGroup = api.findByIdElseThrow(exercise.getExerciseGroup().getId());
            exercise.setExerciseGroup(exerciseGroup);
            return exerciseGroup.getExam().getCourse();
        }
        else {
            Course course = courseRepository.findByIdElseThrow(exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow().getId());
            exercise.setCourse(course);
            return course;
        }
    }

    /**
     * Returns the course of an exercise that was read from the database, for an update that does not trust the course the client names.
     * <p>
     * An exercise is loaded together with its course, so a course exercise already carries what {@link #retrieveCourseOverExerciseGroupOrCourseId(Exercise)} would read a second
     * time. Only call this with an exercise loaded by the server; one built from a request has just the id of a course, which is what the other method is for.
     *
     * @param loadedExercise an exercise read from the database, with its course
     * @return the course of the exercise
     */
    public Course retrieveCourseOfLoadedExercise(Exercise loadedExercise) {
        if (loadedExercise.isExamExercise()) {
            return retrieveCourseOverExerciseGroupOrCourseId(loadedExercise);
        }
        return loadedExercise.getCourseViaExerciseGroupOrCourseMemberElseThrow();
    }

    /**
     * Checks if learning paths are enabled for the given course. If not, a BadRequestException is thrown.
     * <p>
     * If fetching the course from the database is not necessary, prefer using the method {@link #checkLearningPathsEnabledElseThrow(long)} with the course id as parameter.
     *
     * @param course the course to check
     */
    public void checkLearningPathsEnabledElseThrow(@NonNull Course course) {
        if (!course.getLearningPathsEnabled()) {
            throw new BadRequestException("Learning paths are not enabled for this course.");
        }
    }

    /**
     * Checks if learning paths are enabled for the given course. If not, a BadRequestException is thrown.
     *
     * @param courseId the id of the course to check
     */
    public void checkLearningPathsEnabledElseThrow(long courseId) {
        if (!courseRepository.hasLearningPathsEnabled(courseId)) {
            throw new BadRequestException("Learning paths are not enabled for this course.");
        }
    }
}
