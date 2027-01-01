package de.tum.cit.aet.artemis.assessment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.CourseScoreSettingsDTO;
import de.tum.cit.aet.artemis.assessment.dto.ExerciseCourseScoreDTO;
import de.tum.cit.aet.artemis.assessment.dto.MaxAndReachablePointsDTO;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseVariantGroup;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeScoreDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

class CourseScoreCalculationServiceUnitTest {

    private final StudentParticipationTestRepository studentParticipationRepository = mock(StudentParticipationTestRepository.class);

    private final CourseScoreCalculationService courseScoreCalculationService = new CourseScoreCalculationService(studentParticipationRepository, mock(ExerciseRepository.class),
            Optional.empty());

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
    void participationBasedScoreCreditsOnlyTheHighestRatedScorePerExercise() {
        var course = new Course();
        course.setId(1L);
        var exercise = new TextExercise();
        exercise.setId(101L);
        exercise.setCourse(course);
        exercise.setMaxPoints(10.0);
        exercise.setBonusPoints(0.0);
        exercise.setIncludedInOverallScore(IncludedInOverallScore.INCLUDED_COMPLETELY);

        var scores = courseScoreCalculationService.calculateCourseScoreForStudentParticipations(1L, CourseScoreSettingsDTO.from(course), null, 1L,
                List.of(ratedParticipation(exercise, 1L, 50.0), ratedParticipation(exercise, 2L, 60.0)), new MaxAndReachablePointsDTO(10.0, 10.0, 0.0), List.of());

        assertThat(scores.absoluteScore()).isEqualTo(6.0);
        assertThat(scores.currentRelativeScore()).isEqualTo(60.0);
    }

    @Test
    void laterUnratedOrIncompleteResultsCannotDisplaceTheLatestRatedGrade() {
        var participation = ratedParticipation(new TextExercise(), 1L, 80.0);
        var date = ZonedDateTime.parse("2026-01-02T12:00:00Z");
        var submission = new TextSubmission();
        submission.addResult(new Result().rated(true).score(60.0).completionDate(date));
        submission.addResult(new Result().rated(false).score(95.0).completionDate(date.plusMinutes(5)));
        submission.addResult(new Result().rated(true).score(100.0));
        participation.addSubmission(submission);

        assertThat(courseScoreCalculationService.getResultForParticipation(participation, null).getScore()).isEqualTo(60.0);
        assertThat(courseScoreCalculationService.getResultForParticipation(participation, date.plusHours(1)).getScore()).isEqualTo(60.0);
    }

    @Test
    void creditsGradedPresentationPointsWithoutExerciseParticipations() {
        var course = new Course();
        course.setId(1L);
        var gradingScale = new GradingScale();
        gradingScale.setCourse(course);
        gradingScale.setPresentationsNumber(2);
        gradingScale.setPresentationsWeight(20.0);
        long studentId = 2L;
        when(studentParticipationRepository.sumPresentationScoreByStudentIdAndCourseId(course.getId(), studentId)).thenReturn(150.0);

        var scores = courseScoreCalculationService.calculateCourseScoreForStudentParticipations(1L, CourseScoreSettingsDTO.from(course), gradingScale, studentId, List.of(),
                new MaxAndReachablePointsDTO(20.0, 20.0, 4.0), List.of());

        assertThat(scores.presentationScore()).isEqualTo(3.0);
        assertThat(scores.absoluteScore()).isEqualTo(3.0);
        assertThat(scores.currentRelativeScore()).isEqualTo(15.0);
        verify(studentParticipationRepository).sumPresentationScoreByStudentIdAndCourseId(course.getId(), studentId);
    }

    @Test
    void returnsZeroWithoutParticipationsOrReachablePresentationPoints() {
        var course = new Course();
        var gradingScale = new GradingScale();
        gradingScale.setCourse(course);
        gradingScale.setPresentationsNumber(2);
        gradingScale.setPresentationsWeight(20.0);

        var scores = courseScoreCalculationService.calculateCourseScoreForStudentParticipations(1L, CourseScoreSettingsDTO.from(course), gradingScale, 2L, List.of(),
                new MaxAndReachablePointsDTO(0.0, 0.0, 0.0), List.of());

        assertThat(scores.presentationScore()).isZero();
        assertThat(scores.absoluteScore()).isZero();
        assertThat(scores.relativeScore()).isZero();
        assertThat(scores.currentRelativeScore()).isZero();
        verifyNoInteractions(studentParticipationRepository);
    }

    @Test
    void achievedPointsPerVariantGroupApplyTeamPlagiarismDeductionToEveryMember() {
        var group = new ExerciseVariantGroup();
        group.setId(200L);
        group.setMaxPoints(100.0);
        var variantCourse = new Course();
        variantCourse.setId(1L);
        TextExercise variant1 = variantExercise(101L, variantCourse, group);
        TextExercise variant2 = variantExercise(102L, variantCourse, group);
        User firstStudent = new User();
        firstStudent.setId(1L);
        User secondStudent = new User();
        secondStudent.setId(2L);
        Team team = new Team();
        team.setStudents(Set.of(firstStudent, secondStudent));

        StudentParticipation participation1 = ratedParticipation(variant1, 1L, 100.0);
        participation1.setParticipant(team);
        StudentParticipation participation2 = ratedParticipation(variant2, 2L, 100.0);
        participation2.setParticipant(team);
        PlagiarismCase teamPlagiarism = new PlagiarismCase();
        teamPlagiarism.setTeam(team);
        teamPlagiarism.setExercise(variant1);
        teamPlagiarism.setVerdict(PlagiarismVerdict.POINT_DEDUCTION);
        teamPlagiarism.setVerdictPointDeduction(50);

        List<StudentParticipation> participations = List.of(participation1, participation2);
        assertThat(courseScoreCalculationService.calculateAchievedPointsPerVariantGroup(variantCourse.getId(), CourseScoreSettingsDTO.from(variantCourse), 1L, participations,
                List.of(teamPlagiarism))).containsExactlyInAnyOrderEntriesOf(Map.of(200L, 7.5));
        assertThat(courseScoreCalculationService.calculateAchievedPointsPerVariantGroup(variantCourse.getId(), CourseScoreSettingsDTO.from(variantCourse), 2L, participations,
                List.of(teamPlagiarism))).containsExactlyInAnyOrderEntriesOf(Map.of(200L, 7.5));
    }

    private static TextExercise variantExercise(long id, Course course, ExerciseVariantGroup group) {
        var exercise = new TextExercise();
        exercise.setId(id);
        exercise.setCourse(course);
        exercise.setMaxPoints(5.0);
        exercise.setBonusPoints(0.0);
        exercise.setIncludedInOverallScore(IncludedInOverallScore.INCLUDED_COMPLETELY);
        exercise.setDueDate(ZonedDateTime.parse("2026-01-02T12:00:00Z"));
        exercise.setExerciseVariantGroup(group);
        return exercise;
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
