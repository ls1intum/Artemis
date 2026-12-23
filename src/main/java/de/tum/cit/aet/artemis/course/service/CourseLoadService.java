package de.tum.cit.aet.artemis.course.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.atlas.api.CompetencyRepositoryApi;
import de.tum.cit.aet.artemis.atlas.api.PrerequisitesApi;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.Prerequisite;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exam.api.ExamRepositoryApi;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.lecture.api.LectureRepositoryApi;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;

/**
 * Service for loading courses with a lot of related entities that's best not done in a single query.
 */
@Service
@Profile(PROFILE_CORE)
@Lazy
public class CourseLoadService {

    private final Optional<LectureRepositoryApi> lectureRepositoryApi;

    private final Optional<CompetencyRepositoryApi> competencyRepositoryApi;

    private final Optional<PrerequisitesApi> prerequisitesApi;

    private final Optional<ExamRepositoryApi> examRepositoryApi;

    private final CourseRepository courseRepository;

    private final ExerciseRepository exerciseRepository;

    public CourseLoadService(CourseRepository courseRepository, ExerciseRepository exerciseRepository, Optional<LectureRepositoryApi> lectureRepositoryApi,
            Optional<CompetencyRepositoryApi> competencyRepositoryApi, Optional<PrerequisitesApi> prerequisitesApi, Optional<ExamRepositoryApi> examRepositoryApi) {
        this.courseRepository = courseRepository;
        this.exerciseRepository = exerciseRepository;
        this.lectureRepositoryApi = lectureRepositoryApi;
        this.competencyRepositoryApi = competencyRepositoryApi;
        this.prerequisitesApi = prerequisitesApi;
        this.examRepositoryApi = examRepositoryApi;
    }

    /**
     * Attach the course content consumed by chat to the already loaded course. Its payload does not include prerequisites.
     *
     * @param course the course selected for the chat
     */
    public void loadContentForChat(Course course) {
        ZonedDateTime now = ZonedDateTime.now();
        loadExercisesLecturesAndCompetencies(course, now);
        Set<Exam> visibleExams = new HashSet<>();
        if (examRepositoryApi.isPresent()) {
            visibleExams = examRepositoryApi.orElseThrow().findAllVisibleByCourseId(course.getId(), now);
        }
        course.setExams(visibleExams);
    }

    /**
     * Loads a course with all its exercises, lectures, lecture units, competencies and prerequisites.
     *
     * @param courseId the ID of the course to load
     * @return the course with all its related entities loaded
     */
    public Course loadCourseWithExercisesLecturesLectureUnitsCompetenciesAndPrerequisites(long courseId) {
        ZonedDateTime now = ZonedDateTime.now();
        Course course = courseRepository.findByIdElseThrow(courseId);
        loadExercisesLecturesAndCompetencies(course, now);
        Set<Prerequisite> prerequisites = new HashSet<>();
        if (prerequisitesApi.isPresent()) {
            prerequisites = prerequisitesApi.orElseThrow().findAllByCourseId(courseId);
        }
        course.setPrerequisites(prerequisites);
        return course;
    }

    private void loadExercisesLecturesAndCompetencies(Course course, ZonedDateTime now) {
        long courseId = course.getId();
        Set<Exercise> releasedExercises = exerciseRepository.findAllReleasedExercisesByCourseId(courseId, now);
        Set<Lecture> lectures = new HashSet<>();
        if (lectureRepositoryApi.isPresent()) {
            lectures = lectureRepositoryApi.orElseThrow().findAllByCourseIdWithEagerLectureUnits(courseId);
        }
        Set<Competency> competencies = new HashSet<>();
        if (competencyRepositoryApi.isPresent()) {
            competencies = competencyRepositoryApi.orElseThrow().findAllCompetenciesByCourseId(courseId);
        }
        course.setExercises(releasedExercises);
        course.setLectures(lectures);
        course.setCompetencies(competencies);
    }

}
