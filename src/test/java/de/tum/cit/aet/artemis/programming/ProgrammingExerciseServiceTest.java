package de.tum.cit.aet.artemis.programming;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseDetailsService;

class ProgrammingExerciseServiceTest extends AbstractProgrammingIntegrationIndependentTest {

    private static final String TEST_PREFIX = "progexservice";

    @Autowired
    private ProgrammingExerciseDetailsService programmingExerciseDetailsService;

    private ProgrammingExercise programmingExercise1;

    private ProgrammingExercise programmingExercise2;

    @BeforeEach
    void init() {
        userUtilService.addUsers(TEST_PREFIX, 0, 0, 0, 2);
        var course1 = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        var course2 = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);

        programmingExercise1 = ExerciseUtilService.getFirstExerciseWithType(course1, ProgrammingExercise.class);
        programmingExercise2 = ExerciseUtilService.getFirstExerciseWithType(course2, ProgrammingExercise.class);

        programmingExercise1.setReleaseDate(null);
        programmingExercise2.setReleaseDate(null);
        programmingExercise1 = programmingExerciseRepository.save(programmingExercise1);
        programmingExercise2 = programmingExerciseRepository.save(programmingExercise2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldFindProgrammingExerciseWithBuildAndTestDateInFuture() {
        programmingExercise1.setBuildAndTestStudentSubmissionsAfterDueDate(ZonedDateTime.now().plusHours(1));
        programmingExerciseRepository.save(programmingExercise1);
        programmingExercise2.setBuildAndTestStudentSubmissionsAfterDueDate(ZonedDateTime.now().minusHours(1));
        programmingExerciseRepository.save(programmingExercise2);

        List<ProgrammingExercise> programmingExercises = programmingExerciseRepository.findAllWithBuildAndTestAfterDueDateInFuture();
        assertThat(programmingExercises).contains(programmingExercise1).doesNotContain(programmingExercise2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void loadWithLatestResults_shouldContainResults() {
        programmingExercise1 = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(programmingExercise1.getId());
        Submission templateSubmission = participationUtilService.addSubmission(programmingExercise1.getTemplateParticipation(), new ProgrammingSubmission());
        participationUtilService.addResultToSubmission(null, null, templateSubmission);
        // this is a submission without results
        Submission solutionSubmission = participationUtilService.addSubmission(programmingExercise1.getSolutionParticipation(), new ProgrammingSubmission());

        var response = programmingExerciseDetailsService.loadWithLatestResults(programmingExercise1.getId(), List.of());

        assertThat(response.templateParticipation().submissions()).singleElement().satisfies(submission -> {
            assertThat(submission.id()).isEqualTo(templateSubmission.getId());
            assertThat(submission.results()).hasSize(1).doesNotContainNull();
        });
        assertThat(response.solutionParticipation().submissions()).singleElement().satisfies(submission -> {
            assertThat(submission.id()).isEqualTo(solutionSubmission.getId());
            assertThat(submission.results()).isEmpty();
        });
    }
}
