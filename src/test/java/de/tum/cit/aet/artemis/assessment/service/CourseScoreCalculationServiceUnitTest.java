package de.tum.cit.aet.artemis.assessment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.ExerciseCourseScoreDTO;
import de.tum.cit.aet.artemis.assessment.dto.MaxAndReachablePointsDTO;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeScoreDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.notification.repository.UserCourseNotificationStatusRepository;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

class CourseScoreCalculationServiceUnitTest {

    private final CourseScoreCalculationService courseScoreCalculationService = new CourseScoreCalculationService(mock(StudentParticipationRepository.class),
            mock(ExerciseRepository.class), Optional.empty(), mock(UserCourseNotificationStatusRepository.class));

    @Test
    void examBonusCreditsOnlyTheHighestRatedScorePerExercise() {
        var course = new Course();
        course.setId(1L);
        long studentId = 1L;
        var exercise = new ExerciseCourseScoreDTO(101L, ExerciseType.TEXT, IncludedInOverallScore.INCLUDED_COMPLETELY, AssessmentType.MANUAL, null, null, null, 10.0, 0.0,
                course.getId(), null, null);
        var gradeScores = List.of(new CourseGradeScoreDTO(1L, studentId, 101L, 60.0, true, null, ExerciseType.TEXT),
                new CourseGradeScoreDTO(1L, studentId, 101L, 55.0, true, null, ExerciseType.TEXT),
                new CourseGradeScoreDTO(2L, studentId, 101L, 50.0, true, null, ExerciseType.TEXT),
                new CourseGradeScoreDTO(3L, studentId, 101L, 100.0, false, null, ExerciseType.TEXT));

        var scores = courseScoreCalculationService.calculateCourseScoreForStudent(course, null, studentId, gradeScores, new MaxAndReachablePointsDTO(10.0, 10.0, 0.0), List.of(),
                Set.of(exercise));

        assertThat(scores.absoluteScore()).isEqualTo(6.0);
        assertThat(scores.currentRelativeScore()).isEqualTo(60.0);
    }

    @Test
    void participationBasedScoreCreditsBothDistinctRatedParticipations() {
        var course = new Course();
        course.setId(1L);
        var exercise = new TextExercise();
        exercise.setId(101L);
        exercise.setCourse(course);
        exercise.setMaxPoints(10.0);
        exercise.setBonusPoints(0.0);
        exercise.setIncludedInOverallScore(IncludedInOverallScore.INCLUDED_COMPLETELY);

        var scores = courseScoreCalculationService.calculateCourseScoreForStudentParticipations(course, null, 1L,
                List.of(ratedParticipation(exercise, 1L, 50.0), ratedParticipation(exercise, 2L, 60.0)), new MaxAndReachablePointsDTO(10.0, 10.0, 0.0), List.of());

        assertThat(scores.absoluteScore()).isEqualTo(11.0);
        assertThat(scores.currentRelativeScore()).isEqualTo(110.0);
    }

    private static StudentParticipation ratedParticipation(TextExercise exercise, long participationId, double score) {
        var participation = new StudentParticipation();
        participation.setId(participationId);
        participation.setExercise(exercise);
        var submission = new TextSubmission();
        var result = new Result();
        result.setRated(true);
        result.setScore(score);
        result.setCompletionDate(ZonedDateTime.parse("2026-01-01T12:00:00Z"));
        submission.addResult(result);
        participation.addSubmission(submission);
        return participation;
    }
}
