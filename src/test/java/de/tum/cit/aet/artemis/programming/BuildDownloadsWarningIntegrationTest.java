package de.tum.cit.aet.artemis.programming;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.programming.domain.BuildDownloadsWarning;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseListItemDTO;

/**
 * The warning about what a template or solution build downloaded is written with a query that only touches its own column, and it has to come back as the instructor's
 * client reads it.
 */
class BuildDownloadsWarningIntegrationTest extends AbstractProgrammingIntegrationLocalCILocalVCTest {

    private static final String TEST_PREFIX = "builddownloads";

    private static final BuildDownloadsWarning WARNING = new BuildDownloadsWarning("ls1tum/artemis-maven-template:java25-3", 178,
            List.of("GRADLE_DISTRIBUTION", "GRADLE_DEPENDENCY"), "Gradle 9.8.1; de.tum.cit.ase:ares:2.2.2 (+27)");

    @Autowired
    private JsonMapper jsonMapper;

    private Course course;

    private ProgrammingExercise exercise;

    @BeforeEach
    void init() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 1, 1);
        course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        exercise = ExerciseUtilService.getFirstExerciseWithType(course, ProgrammingExercise.class);
    }

    @Test
    void storesReadsAndRemovesTheWarningOfTheTemplateParticipation() throws Exception {
        long templateId = exercise.getTemplateParticipation().getId();

        templateProgrammingExerciseParticipationRepository.updateBuildDownloads(templateId, WARNING);

        var stored = templateProgrammingExerciseParticipationRepository.findById(templateId).orElseThrow();
        assertThat(stored.getBuildDownloads()).isEqualTo(WARNING);
        assertThat(jsonMapper.writeValueAsString(stored)).contains("\"buildDownloads\"").contains("\"dockerImage\":\"ls1tum/artemis-maven-template:java25-3\"")
                .contains("\"megabytes\":178").contains("\"kinds\":[\"GRADLE_DISTRIBUTION\",\"GRADLE_DEPENDENCY\"]");

        templateProgrammingExerciseParticipationRepository.updateBuildDownloads(templateId, null);

        var removed = templateProgrammingExerciseParticipationRepository.findById(templateId).orElseThrow();
        assertThat(removed.getBuildDownloads()).isNull();
        assertThat(jsonMapper.writeValueAsString(removed)).doesNotContain("buildDownloads");
    }

    @Test
    void storesTheWarningOfTheSolutionParticipationWithoutTouchingTheTemplate() {
        long templateId = exercise.getTemplateParticipation().getId();
        long solutionId = exercise.getSolutionParticipation().getId();

        solutionProgrammingExerciseParticipationRepository.updateBuildDownloads(solutionId, WARNING);

        assertThat(solutionProgrammingExerciseParticipationRepository.findById(solutionId).orElseThrow().getBuildDownloads()).isEqualTo(WARNING);
        assertThat(templateProgrammingExerciseParticipationRepository.findById(templateId).orElseThrow().getBuildDownloads()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void showsTheWarningOfTheTemplateAndSolutionInTheExerciseListUntilItIsRemoved() throws Exception {
        templateProgrammingExerciseParticipationRepository.updateBuildDownloads(exercise.getTemplateParticipation().getId(), WARNING);
        solutionProgrammingExerciseParticipationRepository.updateBuildDownloads(exercise.getSolutionParticipation().getId(), WARNING);

        var listed = request.getList("/api/programming/courses/" + course.getId() + "/programming-exercises", HttpStatus.OK, ProgrammingExerciseListItemDTO.class);

        var item = listed.stream().filter(candidate -> candidate.id().equals(exercise.getId())).findFirst().orElseThrow();
        assertThat(item.templateParticipation().buildDownloads()).isEqualTo(WARNING);
        assertThat(item.solutionParticipation().buildDownloads()).isEqualTo(WARNING);

        templateProgrammingExerciseParticipationRepository.updateBuildDownloads(exercise.getTemplateParticipation().getId(), null);

        var afterwards = request.getList("/api/programming/courses/" + course.getId() + "/programming-exercises", HttpStatus.OK, ProgrammingExerciseListItemDTO.class);
        assertThat(afterwards.getFirst().templateParticipation().buildDownloads()).isNull();
        assertThat(afterwards.getFirst().solutionParticipation().buildDownloads()).isEqualTo(WARNING);
    }
}
