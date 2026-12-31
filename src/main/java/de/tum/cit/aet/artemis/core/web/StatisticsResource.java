package de.tum.cit.aet.artemis.core.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.admin.domain.GraphType;
import de.tum.cit.aet.artemis.admin.domain.StatisticsView;
import de.tum.cit.aet.artemis.admin.dto.CourseManagementStatisticsDTO;
import de.tum.cit.aet.artemis.admin.service.StatisticsService;
import de.tum.cit.aet.artemis.core.domain.SpanType;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastTutorInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastTutorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseManagementStatisticsDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for managing statistics.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.COURSE_STATISTICS)
@RestController
@RequestMapping("api/core/")
public class StatisticsResource {

    private final StatisticsService statisticsService;

    private final AuthorizationCheckService authorizationCheckService;

    private final CourseRepository courseRepository;

    private final ExerciseRepository exerciseRepository;

    public StatisticsResource(StatisticsService statisticsService, AuthorizationCheckService authorizationCheckService, CourseRepository courseRepository,
            ExerciseRepository exerciseRepository) {
        this.statisticsService = statisticsService;
        this.authorizationCheckService = authorizationCheckService;
        this.courseRepository = courseRepository;
        this.exerciseRepository = exerciseRepository;
    }

    /**
     * GET management/statistics/data-for-content : get the graph data in the last "span" days in the given period for a specific entity, like course,
     * exercise or exam.
     *
     * @param span        the spanTime of which the amount should be calculated
     * @param periodIndex an index indicating which time period, 0 is current week, -1 is one week in the past, -2 is two weeks in the past ...
     * @param graphType   the type of graph the data should be fetched
     * @param view        the view in which the data will be displayed (Artemis, Course, Exercise)
     * @param entityId    the id of the entity (Course, exercise or exam) for which the data should be fetched
     * @return the ResponseEntity with status 200 (OK) and the data in body, or status 404 (Not Found)
     */
    @GetMapping("management/statistics/data-for-content")
    @EnforceAtLeastStudent
    @ManualConfig
    @Operation(summary = "Get the numbers of a chart of a course or an exercise", description = "The user must be at least a tutor in the course.")
    @ApiResponse(responseCode = "200", description = "One number for each part of the period, the oldest first.")
    @ApiResponse(responseCode = "400", description = "A parameter is missing or invalid.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The user is not at least a tutor in the course.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The course or the exercise does not exist.", content = @Content)
    @ApiResponse(responseCode = "500", description = "The server cannot count this for an exercise, or the view is ARTEMIS.", content = @Content)
    public ResponseEntity<List<Integer>> getChartData(@Parameter(description = "The length of the period.") @RequestParam SpanType span,
            @Parameter(description = "Which period to look at: 0 is the current one, -1 is the one before it.") @RequestParam Integer periodIndex,
            @Parameter(description = "What to count. For an exercise, the server refuses RELEASED_EXERCISES, EXERCISES_DUE, CONDUCTED_EXAMS, EXAM_PARTICIPATIONS and EXAM_REGISTRATIONS.") @RequestParam GraphType graphType,
            @Parameter(description = "Whether the id names a course or an exercise. The server refuses ARTEMIS.") @RequestParam StatisticsView view,
            @Parameter(description = "The id of the course or the exercise.") @RequestParam Long entityId) {
        var courseId = 0L;
        switch (view) {
            case COURSE -> courseId = entityId;
            case EXERCISE -> courseId = exerciseRepository.findCourseIdByExerciseId(entityId).orElseThrow(() -> new EntityNotFoundException("Exercise", entityId));
            case ARTEMIS -> throw new UnsupportedOperationException("Unsupported view: " + view);
        }
        if (view == StatisticsView.COURSE && !courseRepository.existsById(courseId)) {
            throw new EntityNotFoundException("Course", courseId);
        }
        authorizationCheckService.checkIsAtLeastRoleInCourseElseThrow(Role.TEACHING_ASSISTANT, courseId);
        return ResponseEntity.ok(this.statisticsService.getChartData(span, periodIndex, graphType, view, entityId));
    }

    /**
     * GET management/statistics/course-statistics : get the data for the average score graph in the course statistics
     *
     * @param courseId the id of the course for which the data should be fetched
     * @return the ResponseEntity with status 200 (OK) and the data in body, or status 404 (Not Found)
     */
    @GetMapping("management/statistics/course-statistics")
    @EnforceAtLeastTutorInCourse
    @Operation(summary = "Get the average scores of a course and its exercises")
    @ApiResponse(responseCode = "200", description = "The average scores of the course and of each exercise that has a score.")
    @ApiResponse(responseCode = "400", description = "The id is missing or invalid.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The user is not at least a tutor in the course.", content = @Content)
    public ResponseEntity<CourseManagementStatisticsDTO> getCourseStatistics(@Parameter(description = "The id of the course.") @RequestParam Long courseId) {
        return ResponseEntity.ok(this.statisticsService.getCourseStatistics(courseId));
    }

    /**
     * GET management/statistics/exercise-statistics: get the data for the score distribution in the exercise statistics
     *
     * @param exerciseId the id of the exercise for which the data should be fetched
     * @return the ResponseEntity with status 200 (OK) and the data in body, or status 404 (Not Found)
     */
    @FeatureUsage(UserFeature.EXERCISE_SCORES)
    @GetMapping("management/statistics/exercise-statistics")
    @EnforceAtLeastTutorInExercise
    @Operation(summary = "Get the scores, participations and posts of an exercise")
    @ApiResponse(responseCode = "200", description = "The statistics of the exercise.")
    @ApiResponse(responseCode = "400", description = "The id is missing or invalid.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The user is not at least a tutor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The exercise does not exist.", content = @Content)
    public ResponseEntity<ExerciseManagementStatisticsDTO> getExerciseStatistics(@Parameter(description = "The id of the exercise.") @RequestParam Long exerciseId) {
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        var exerciseManagementStatisticsDTO = statisticsService.getExerciseStatistics(exercise);
        return ResponseEntity.ok(exerciseManagementStatisticsDTO);
    }
}
