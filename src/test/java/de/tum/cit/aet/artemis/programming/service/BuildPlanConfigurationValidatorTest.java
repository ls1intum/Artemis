package de.tum.cit.aet.artemis.programming.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.build.BuildPhaseCondition;
import de.tum.cit.aet.artemis.programming.dto.BuildContainerDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildContainerRepositoryDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildPhaseDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildPlanPhasesDTO;

class BuildPlanConfigurationValidatorTest {

    private static final String DOCKER_IMAGE = "ghcr.io/ls1intum/artemis-maven-template:latest";

    private static BuildPhaseDTO phase(String name) {
        return new BuildPhaseDTO(name, "echo " + name, BuildPhaseCondition.ALWAYS, false, List.of());
    }

    private static BuildPlanPhasesDTO planOf(BuildContainerDTO... containers) {
        return new BuildPlanPhasesDTO(null, null, List.of(containers));
    }

    private static String errorKeyOf(BuildPlanPhasesDTO buildPlan) {
        try {
            BuildPlanConfigurationValidator.validate(buildPlan, 0);
        }
        catch (BadRequestAlertException exception) {
            return exception.getErrorKey();
        }
        throw new AssertionError("Expected the build plan to be rejected, but it was accepted");
    }

    @Test
    void testAcceptsValidMultiContainerBuildPlan() {
        var plan = planOf(new BuildContainerDTO("student_tests", DOCKER_IMAGE, List.of(phase("compile"), phase("test"))),
                new BuildContainerDTO("instructor_tests", DOCKER_IMAGE, List.of(phase("compile"))));

        assertThatCode(() -> BuildPlanConfigurationValidator.validate(plan, 0)).doesNotThrowAnyException();
    }

    @Test
    void testAcceptsLegacyBuildPlan() {
        var legacyPlan = new BuildPlanPhasesDTO(List.of(phase("compile")), DOCKER_IMAGE);

        assertThatCode(() -> BuildPlanConfigurationValidator.validate(legacyPlan, 0)).doesNotThrowAnyException();
    }

    @Test
    void testRejectsBuildPlanWithoutContainers() {
        assertThat(errorKeyOf(new BuildPlanPhasesDTO(null, null, List.of()))).isEqualTo("emptyBuildPlan");
        assertThat(errorKeyOf(new BuildPlanPhasesDTO(List.of(), DOCKER_IMAGE))).isEqualTo("emptyBuildPlan");
    }

    @Test
    void testRejectsContainerWithoutPhases() {
        assertThat(errorKeyOf(planOf(new BuildContainerDTO("tests", DOCKER_IMAGE, List.of())))).isEqualTo("emptyBuildContainer");
    }

    @Test
    void testRejectsDuplicateContainerNamesCaseInsensitively() {
        var plan = planOf(new BuildContainerDTO("tests", DOCKER_IMAGE, List.of(phase("compile"))), new BuildContainerDTO("Tests", DOCKER_IMAGE, List.of(phase("compile"))));

        assertThat(errorKeyOf(plan)).isEqualTo("duplicateBuildContainerName");
    }

    @Test
    void testRejectsNullContainer() {
        // a build plan inside the build config of an exercise update is not bean validated, so a null element reaches the validator
        var plan = new BuildPlanPhasesDTO(null, null, Collections.singletonList(null));

        assertThat(errorKeyOf(plan)).isEqualTo("invalidBuildContainerName");
    }

    @Test
    void testRejectsBlankContainerImage() {
        assertThat(errorKeyOf(planOf(new BuildContainerDTO("tests", "  ", List.of(phase("compile")))))).isEqualTo("blankDockerImage");
        assertThat(errorKeyOf(new BuildPlanPhasesDTO(List.of(phase("compile")), " "))).isEqualTo("blankDockerImage");
    }

    @Test
    void testRejectsNonPositiveContainerTimeout() {
        // the annotation on the DTO only runs for the build plan endpoint; the exercise update path relies on the validator
        assertThat(errorKeyOf(planOf(new BuildContainerDTO("tests", DOCKER_IMAGE, null, List.of(phase("compile")), 0)))).isEqualTo("invalidBuildContainerTimeout");
        assertThat(errorKeyOf(planOf(new BuildContainerDTO("tests", DOCKER_IMAGE, null, List.of(phase("compile")), -30)))).isEqualTo("invalidBuildContainerTimeout");
        assertThatCode(() -> BuildPlanConfigurationValidator.validate(planOf(new BuildContainerDTO("tests", DOCKER_IMAGE, null, List.of(phase("compile")), 90)), 0))
                .doesNotThrowAnyException();
    }

    @Test
    void testRejectsContainerTimeoutAboveTheExerciseTimeout() {
        var plan = planOf(new BuildContainerDTO("tests", DOCKER_IMAGE, null, List.of(phase("compile")), 120));

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> BuildPlanConfigurationValidator.validate(plan, 60))
                .extracting(BadRequestAlertException::getErrorKey).isEqualTo("buildContainerTimeoutExceedsExerciseTimeout");
        assertThatCode(() -> BuildPlanConfigurationValidator.validate(plan, 120)).as("a container may use the whole exercise timeout").doesNotThrowAnyException();
        // an exercise timeout of 0 means the instance default, which bounds every job on the agent
        assertThatCode(() -> BuildPlanConfigurationValidator.validate(plan, 0)).doesNotThrowAnyException();
    }

    @Test
    void testAcceptsContainerWithoutImage() {
        // null selects the default image of the exercise
        assertThatCode(() -> BuildPlanConfigurationValidator.validate(planOf(new BuildContainerDTO("tests", null, List.of(phase("compile")))), 0)).doesNotThrowAnyException();
    }

    @Test
    void testAcceptsEmptyRepositorySelection() {
        // an empty selection scopes the container to the assignment repository alone; it is kept on write, see BuildContainerDTO
        var container = new BuildContainerDTO("student_tests", DOCKER_IMAGE, List.of(), List.of(phase("test")));

        assertThatCode(() -> BuildPlanConfigurationValidator.validate(planOf(container), 0)).doesNotThrowAnyException();
    }

    @Test
    void testRejectsARepositorySelectionWithoutAType() {
        // bean validation skips a null list element and only runs on the build plan endpoint; the exercise update path relies on this check
        var withNullEntry = new BuildContainerDTO("student_tests", DOCKER_IMAGE, Arrays.asList((BuildContainerRepositoryDTO) null), List.of(phase("test")));
        var withoutType = new BuildContainerDTO("student_tests", DOCKER_IMAGE, List.of(new BuildContainerRepositoryDTO(null)), List.of(phase("test")));

        assertThat(errorKeyOf(planOf(withNullEntry))).isEqualTo("invalidBuildContainerRepository");
        assertThat(errorKeyOf(planOf(withoutType))).isEqualTo("invalidBuildContainerRepository");
    }

    @Test
    void testRejectsARepositorySelectedByName() {
        var named = new BuildContainerDTO("student_tests", DOCKER_IMAGE, List.of(new BuildContainerRepositoryDTO(RepositoryType.AUXILIARY, "helpers")), List.of(phase("test")));

        assertThat(errorKeyOf(planOf(named))).isEqualTo("namedBuildContainerRepository");
        assertThatCode(() -> BuildPlanConfigurationValidator
                .validate(planOf(new BuildContainerDTO("student_tests", DOCKER_IMAGE, List.of(new BuildContainerRepositoryDTO(RepositoryType.TESTS)), List.of(phase("test")))), 0))
                .doesNotThrowAnyException();
    }

    @Test
    void testRejectsInvalidContainerName() {
        assertThat(errorKeyOf(planOf(new BuildContainerDTO("student tests", DOCKER_IMAGE, List.of(phase("compile")))))).isEqualTo("invalidBuildContainerName");
        assertThat(errorKeyOf(planOf(new BuildContainerDTO("1tests", DOCKER_IMAGE, List.of(phase("compile")))))).isEqualTo("invalidBuildContainerName");
    }

    @Test
    void testRejectsInvalidPhaseName() {
        assertThat(errorKeyOf(planOf(new BuildContainerDTO("tests", DOCKER_IMAGE, List.of(phase("invalid phase")))))).isEqualTo("invalidBuildPhaseName");
    }

    @Test
    void testRejectsReservedPhaseName() {
        assertThat(errorKeyOf(planOf(new BuildContainerDTO("tests", DOCKER_IMAGE, List.of(phase("main")))))).isEqualTo("reservedBuildPhaseName");
    }

    @Test
    void testRejectsDuplicatePhaseNamesWithinAContainer() {
        var plan = planOf(new BuildContainerDTO("tests", DOCKER_IMAGE, List.of(phase("compile"), phase("Compile"))));

        assertThat(errorKeyOf(plan)).isEqualTo("duplicateBuildPhaseName");
    }

    @Test
    void testAcceptsSamePhaseNameInDifferentContainers() {
        // containers execute independently, so a phase name only has to be unique within its container
        var plan = planOf(new BuildContainerDTO("student_tests", DOCKER_IMAGE, List.of(phase("compile"))),
                new BuildContainerDTO("instructor_tests", DOCKER_IMAGE, List.of(phase("compile"))));

        assertThatCode(() -> BuildPlanConfigurationValidator.validate(plan, 0)).doesNotThrowAnyException();
    }

    @Test
    void testNamesTheOffendingContainerAndPhase() {
        var plan = planOf(new BuildContainerDTO("student_tests", DOCKER_IMAGE, List.of(phase("compile"))),
                new BuildContainerDTO("instructor_tests", DOCKER_IMAGE, List.of(phase("test"), phase("test"))));

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> BuildPlanConfigurationValidator.validate(plan, 0)).satisfies(exception -> {
            var properties = exception.getBody().getProperties();
            assertThat(properties).isNotNull();
            // the client resolves the alert text from "message" and interpolates "params" into it, so both are required
            assertThat(properties).containsEntry("message", "error.duplicateBuildPhaseName");
            assertThat(properties.get("params")).isEqualTo(Map.of("container", "instructor_tests", "phase", "test"));
        });
    }
}
