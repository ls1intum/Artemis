package de.tum.cit.aet.artemis.programming;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import javax.sql.DataSource;

import org.hibernate.LazyInitializationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.repository.SolutionProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.programming.test_repository.TemplateProgrammingExerciseParticipationTestRepository;

/**
 * The template and the solution participation belong to their exercise like the participation of a student, but they are no work of a student.
 */
class BaseParticipationIntegrationTest extends AbstractProgrammingIntegrationIndependentTest {

    private static final String TEST_PREFIX = "baseparticipation";

    @Autowired
    private TemplateProgrammingExerciseParticipationTestRepository templateParticipationRepository;

    @Autowired
    private SolutionProgrammingExerciseParticipationRepository solutionParticipationRepository;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JsonMapper jsonMapper;

    private ProgrammingExercise exercise;

    @BeforeEach
    void init() {
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 0);
        var course = programmingExerciseUtilService.addCourseWithOneProgrammingExercise();
        long exerciseId = ExerciseUtilService.getFirstExerciseWithType(course, ProgrammingExercise.class).getId();
        exercise = programmingExerciseRepository.findWithTemplateAndSolutionParticipationById(exerciseId).orElseThrow();
    }

    @Test
    void shouldRefuseAParticipationWithoutExercise() {
        for (Participation participation : List.of(new TemplateProgrammingExerciseParticipation(), new SolutionProgrammingExerciseParticipation())) {
            assertThatExceptionOfType(DataIntegrityViolationException.class).isThrownBy(() -> participationRepository.saveAndFlush(participation));
        }
    }

    @Test
    void shouldRefuseASecondParticipationOfTheSameKind() throws SQLException {
        // The index exists on PostgreSQL only
        try (Connection connection = dataSource.getConnection()) {
            assumeTrue(connection.getMetaData().getDatabaseProductName().contains("PostgreSQL"));
        }
        for (Participation participation : List.of(new TemplateProgrammingExerciseParticipation(), new SolutionProgrammingExerciseParticipation())) {
            participation.setExercise(exercise);
            assertThatExceptionOfType(DataIntegrityViolationException.class).isThrownBy(() -> participationRepository.saveAndFlush(participation));
        }
    }

    @Test
    void shouldKeepBaseParticipationsAndStudentParticipationsApart() {
        var student = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + "student1");
        var submissionOfStudent = programmingExerciseUtilService.createProgrammingSubmission(student, false);
        programmingExerciseUtilService.createProgrammingSubmission(exercise.getTemplateParticipation(), false);
        programmingExerciseUtilService.createProgrammingSubmission(exercise.getSolutionParticipation(), false);

        assertThat(exerciseRepository.findByIdWithStudentParticipationsElseThrow(exercise.getId()).getStudentParticipations()).containsExactly(student);
        assertThat(programmingSubmissionRepository.findLatestBuildsByExerciseId(exercise.getId())).extracting(build -> build.submissionId())
                .containsExactly(submissionOfStudent.getId());
    }

    @Test
    void shouldFindBaseParticipationsByBuildPlanWithTheirExercise() {
        var template = templateParticipationRepository.findByBuildPlanIdWithResults(exercise.getTemplateBuildPlanId()).orElseThrow();
        var solution = solutionParticipationRepository.findByBuildPlanIdWithResults(exercise.getSolutionBuildPlanId()).orElseThrow();

        assertThat(template.getProgrammingExercise()).isEqualTo(exercise);
        assertThat(solution.getProgrammingExercise()).isEqualTo(exercise);
    }

    @Test
    void shouldDeleteBaseParticipationsWithTheirExercise() {
        long templateId = exercise.getTemplateParticipation().getId();
        long solutionId = exercise.getSolutionParticipation().getId();

        programmingExerciseRepository.deleteById(exercise.getId());

        assertThat(participationRepository.findAllById(List.of(templateId, solutionId))).isEmpty();
    }

    @Test
    void shouldTellAnUnloadedParticipationFromAMissingOne() {
        ProgrammingExercise notLoaded = programmingExerciseRepository.findByIdElseThrow(exercise.getId());

        assertThatExceptionOfType(LazyInitializationException.class).isThrownBy(notLoaded::getTemplateParticipation);
        assertThatExceptionOfType(LazyInitializationException.class).isThrownBy(notLoaded::getSolutionParticipation);
        assertThat(jsonMapper.writeValueAsString(notLoaded)).doesNotContain("templateParticipation", "solutionParticipation");
        assertThat(jsonMapper.writeValueAsString(exercise)).contains("\"templateParticipation\":{", "\"solutionParticipation\":{");
    }
}
