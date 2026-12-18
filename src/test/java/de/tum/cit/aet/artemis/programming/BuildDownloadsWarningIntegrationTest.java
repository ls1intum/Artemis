package de.tum.cit.aet.artemis.programming;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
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

    private static final ZonedDateTime BUILT = ZonedDateTime.parse("2026-12-15T10:00:00Z");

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

        templateProgrammingExerciseParticipationRepository.updateBuildDownloads(templateId, WARNING, BUILT);

        var stored = templateProgrammingExerciseParticipationRepository.findById(templateId).orElseThrow();
        assertThat(stored.getBuildDownloads()).isEqualTo(WARNING);
        assertThat(jsonMapper.writeValueAsString(stored)).contains("\"buildDownloads\"").contains("\"dockerImage\":\"ls1tum/artemis-maven-template:java25-3\"")
                .contains("\"megabytes\":178").contains("\"kinds\":[\"GRADLE_DISTRIBUTION\",\"GRADLE_DEPENDENCY\"]");

        templateProgrammingExerciseParticipationRepository.updateBuildDownloads(templateId, null, BUILT);

        var removed = templateProgrammingExerciseParticipationRepository.findById(templateId).orElseThrow();
        assertThat(removed.getBuildDownloads()).isNull();
        assertThat(jsonMapper.writeValueAsString(removed)).doesNotContain("buildDownloads");
    }

    @Test
    void storesTheWarningOfTheSolutionParticipationWithoutTouchingTheTemplate() {
        long templateId = exercise.getTemplateParticipation().getId();
        long solutionId = exercise.getSolutionParticipation().getId();

        solutionProgrammingExerciseParticipationRepository.updateBuildDownloads(solutionId, WARNING, BUILT);

        assertThat(solutionProgrammingExerciseParticipationRepository.findById(solutionId).orElseThrow().getBuildDownloads()).isEqualTo(WARNING);
        assertThat(templateProgrammingExerciseParticipationRepository.findById(templateId).orElseThrow().getBuildDownloads()).isNull();
    }

    @Test
    void ignoresTheResultOfABuildThatFinishedBeforeTheOneThatWroteTheWarning() {
        long templateId = exercise.getTemplateParticipation().getId();

        assertThat(templateProgrammingExerciseParticipationRepository.updateBuildDownloads(templateId, null, BUILT)).isOne();
        // A slower follow-up of an older build must neither bring the warning back nor replace a newer value
        assertThat(templateProgrammingExerciseParticipationRepository.updateBuildDownloads(templateId, WARNING, BUILT.minusMinutes(5))).isZero();
        assertThat(templateProgrammingExerciseParticipationRepository.findById(templateId).orElseThrow().getBuildDownloads()).isNull();

        assertThat(templateProgrammingExerciseParticipationRepository.updateBuildDownloads(templateId, WARNING, BUILT.plusMinutes(5))).isOne();
        assertThat(templateProgrammingExerciseParticipationRepository.updateBuildDownloads(templateId, null, BUILT)).isZero();
        assertThat(templateProgrammingExerciseParticipationRepository.findById(templateId).orElseThrow().getBuildDownloads()).isEqualTo(WARNING);
    }

    @Test
    void savingAParticipationThatWasLoadedEarlierKeepsTheWarningOfTheNewerBuild() {
        long templateId = exercise.getTemplateParticipation().getId();
        var loadedEarlier = templateProgrammingExerciseParticipationRepository.findById(templateId).orElseThrow();

        templateProgrammingExerciseParticipationRepository.updateBuildDownloads(templateId, WARNING, BUILT);
        loadedEarlier.setRepositoryUri(loadedEarlier.getRepositoryUri() + "-repaired");
        templateProgrammingExerciseParticipationRepository.save(loadedEarlier);

        var stored = templateProgrammingExerciseParticipationRepository.findById(templateId).orElseThrow();
        assertThat(stored.getRepositoryUri()).endsWith("-repaired");
        assertThat(stored.getBuildDownloads()).isEqualTo(WARNING);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void showsTheWarningOfTheTemplateAndSolutionInTheExerciseListUntilItIsRemoved() throws Exception {
        templateProgrammingExerciseParticipationRepository.updateBuildDownloads(exercise.getTemplateParticipation().getId(), WARNING, BUILT);
        solutionProgrammingExerciseParticipationRepository.updateBuildDownloads(exercise.getSolutionParticipation().getId(), WARNING, BUILT);

        var listed = request.getList("/api/programming/courses/" + course.getId() + "/programming-exercises", HttpStatus.OK, ProgrammingExerciseListItemDTO.class);

        var item = listed.stream().filter(candidate -> candidate.id().equals(exercise.getId())).findFirst().orElseThrow();
        assertThat(item.templateParticipation().buildDownloads()).isEqualTo(WARNING);
        assertThat(item.solutionParticipation().buildDownloads()).isEqualTo(WARNING);

        templateProgrammingExerciseParticipationRepository.updateBuildDownloads(exercise.getTemplateParticipation().getId(), null, BUILT);

        var afterwards = request.getList("/api/programming/courses/" + course.getId() + "/programming-exercises", HttpStatus.OK, ProgrammingExerciseListItemDTO.class);
        assertThat(afterwards.getFirst().templateParticipation().buildDownloads()).isNull();
        assertThat(afterwards.getFirst().solutionParticipation().buildDownloads()).isEqualTo(WARNING);
    }
}
