package de.tum.cit.aet.artemis.programming;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.core.JacksonException;

import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.build.BuildPhaseCondition;
import de.tum.cit.aet.artemis.programming.dto.BuildContainerDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildContainerDockerFlagsDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildContainerRepositoryDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildPhaseDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildPlanPhasesDTO;

class BuildPlanPhasesDTOTest {

    @Test
    void constraints_shouldBoundTokensDepthAndDocumentSize() {
        var constraints = BuildPlanPhasesDTO.BUILD_PLAN_CONFIGURATION_CONSTRAINTS;
        assertThat(constraints.getMaxTokenCount()).isEqualTo(10_000);
        assertThat(constraints.getMaxNestingDepth()).isEqualTo(32);
        assertThat(constraints.getMaxDocumentLength()).isEqualTo(1024L * 1024);
    }

    @Test
    void fromBuildPlanConfiguration_shouldParseRegularConfiguration() throws Exception {
        String configuration = """
                {
                    "phases": [
                        {
                            "name": "test",
                            "script": "./gradlew test",
                            "resultPaths": ["build/test-results/test/*.xml"]
                        }
                    ],
                    "dockerImage": "my/image:1.0"
                }
                """;

        BuildPlanPhasesDTO result = BuildPlanPhasesDTO.fromBuildPlanConfiguration(configuration);

        assertThat(result.dockerImage()).isEqualTo("my/image:1.0");
        assertThat(result.phases()).hasSize(1);
        assertThat(result.phases().getFirst().name()).isEqualTo("test");
        assertThat(result.phases().getFirst().resultPaths()).containsExactly("build/test-results/test/*.xml");
    }

    @Test
    void fromBuildPlanConfiguration_shouldReturnEmptyDtoForBlankInput() throws Exception {
        assertThat(BuildPlanPhasesDTO.fromBuildPlanConfiguration("  ").phases()).isNull();
    }

    @Test
    void roundTrip_shouldPreserveConfiguration() throws Exception {
        BuildPlanPhasesDTO original = new BuildPlanPhasesDTO(
                List.of(new BuildPhaseDTO("test", "./gradlew test", BuildPhaseCondition.ALWAYS, false, List.of("build/test-results/test/*.xml"))), "my/image:1.0");

        BuildPlanPhasesDTO restored = BuildPlanPhasesDTO.fromBuildPlanConfiguration(original.toBuildPlanConfiguration());

        assertThat(restored.dockerImage()).isEqualTo("my/image:1.0");
        assertThat(restored.phases()).hasSize(1);
        assertThat(restored.phases().getFirst().script()).isEqualTo("./gradlew test");
        assertThat(restored.phases().getFirst().resultPaths()).containsExactly("build/test-results/test/*.xml");
    }

    @Test
    void fromBuildPlanConfiguration_shouldRejectExcessivelyManyTokens() {
        String widePhases = buildWidePhasesConfiguration(6_000);

        // readValue wraps the parser-level StreamConstraintsException in a JsonMappingException; both are JacksonException,
        // which is what the callers catch, so the oversized payload is rejected during parsing instead of building a huge tree.
        assertThatThrownBy(() -> BuildPlanPhasesDTO.fromBuildPlanConfiguration(widePhases)).isInstanceOf(JacksonException.class).hasMessageContaining("Token count");
    }

    private static final String DOCKER_IMAGE = "ghcr.io/ls1intum/artemis-maven-template:latest";

    private static BuildPhaseDTO phase(String name) {
        return new BuildPhaseDTO(name, "echo " + name, BuildPhaseCondition.ALWAYS, false, List.of());
    }

    @Test
    void testNormalizesLegacyConfigurationIntoSingleContainer() throws Exception {
        var legacyJson = new BuildPlanPhasesDTO(List.of(phase("compile"), phase("test")), DOCKER_IMAGE).toBuildPlanConfiguration();

        var containers = BuildPlanPhasesDTO.fromBuildPlanConfiguration(legacyJson).effectiveContainers();

        assertThat(containers).singleElement().satisfies(container -> {
            assertThat(container.name()).isEqualTo(BuildContainerDTO.DEFAULT_CONTAINER_NAME);
            assertThat(container.dockerImage()).isEqualTo(DOCKER_IMAGE);
            assertThat(container.phases()).extracting(BuildPhaseDTO::name).containsExactly("compile", "test");
            // a legacy build plan checks out the repositories configured on the exercise, so the container scopes none
            assertThat(container.repositories()).isNull();
        });
    }

    @Test
    void testKeepsScopedRepositoriesOfContainers() throws Exception {
        var studentTests = new BuildContainerDTO("student_tests", DOCKER_IMAGE, List.of(new BuildContainerRepositoryDTO(RepositoryType.USER)), List.of(phase("test")));
        var instructorTests = new BuildContainerDTO("instructor_tests", DOCKER_IMAGE, List.of(new BuildContainerRepositoryDTO(RepositoryType.USER),
                new BuildContainerRepositoryDTO(RepositoryType.TESTS), new BuildContainerRepositoryDTO(RepositoryType.AUXILIARY)), List.of(phase("test")));
        var json = new BuildPlanPhasesDTO(null, null, List.of(studentTests, instructorTests)).toBuildPlanConfiguration();

        var containers = BuildPlanPhasesDTO.fromBuildPlanConfiguration(json).effectiveContainers();

        // the student tests container never receives the test repository, which is what keeps the instructor tests out of it
        assertThat(containers.getFirst().repositories()).extracting(BuildContainerRepositoryDTO::type).containsExactly(RepositoryType.USER);
        assertThat(containers.getLast().repositories()).extracting(BuildContainerRepositoryDTO::type).containsExactly(RepositoryType.USER, RepositoryType.TESTS,
                RepositoryType.AUXILIARY);
    }

    @Test
    void testKeepsTheNameOfARepositorySelectionForTheValidator() throws Exception {
        // repositories are selected by type only; the parser keeps a name so that BuildPlanConfigurationValidator can reject it
        var json = "{\"containers\":[{\"name\":\"tests\",\"repositories\":[{\"type\":\"AUXILIARY\",\"name\":\"grading-utils\"}],\"phases\":[{\"name\":\"test\",\"script\":\"echo\"}]}]}";

        var repository = BuildPlanPhasesDTO.fromBuildPlanConfiguration(json).containers().getFirst().repositories().getFirst();

        assertThat(repository.type()).isEqualTo(RepositoryType.AUXILIARY);
        assertThat(repository.name()).isEqualTo("grading-utils");
    }

    @Test
    void testDistinguishesUnscopedFromScopedToNothingAcrossSerialization() throws Exception {
        // null repositories means unscoped (checkout the exercise repositories); an empty list means scoped to nothing
        // (only the assignment repository). The empty list must survive serialization, otherwise a container scoped to
        // exclude every sensitive repository would be turned back into an unscoped container that receives all of them.
        var unscoped = new BuildContainerDTO("unscoped", DOCKER_IMAGE, null, List.of(phase("test")));
        var scopedToNothing = new BuildContainerDTO("scoped", DOCKER_IMAGE, List.of(), List.of(phase("test")));
        var json = new BuildPlanPhasesDTO(null, null, List.of(unscoped, scopedToNothing)).toBuildPlanConfiguration();

        var containers = BuildPlanPhasesDTO.fromBuildPlanConfiguration(json).effectiveContainers();

        assertThat(containers.getFirst().repositories()).as("unscoped container keeps a null repository list").isNull();
        assertThat(containers.getLast().repositories()).as("scoped-to-nothing container keeps its empty repository list").isEmpty();
    }

    @Test
    void testKeepsTheTimeoutOfContainers() throws Exception {
        var bounded = new BuildContainerDTO("student_tests", DOCKER_IMAGE, null, List.of(phase("test")), 90);
        var json = new BuildPlanPhasesDTO(null, null, List.of(bounded, new BuildContainerDTO("instructor_tests", DOCKER_IMAGE, List.of(phase("test"))))).toBuildPlanConfiguration();

        var containers = BuildPlanPhasesDTO.fromBuildPlanConfiguration(json).effectiveContainers();

        assertThat(containers.getFirst().timeoutSeconds()).isEqualTo(90);
        assertThat(containers.getLast().timeoutSeconds()).as("a container without a timeout uses the exercise's").isNull();
    }

    @Test
    void testKeepsDockerFlagsOfContainers() throws Exception {
        var flags = new BuildContainerDockerFlagsDTO("none", Map.of("MODE", "student"), null, 512, null);
        var limited = new BuildContainerDTO("student_tests", DOCKER_IMAGE, null, List.of(phase("test")), flags);
        var unlimited = new BuildContainerDTO("instructor_tests", DOCKER_IMAGE, List.of(phase("test")));
        var json = new BuildPlanPhasesDTO(null, null, List.of(limited, unlimited)).toBuildPlanConfiguration();

        var containers = BuildPlanPhasesDTO.fromBuildPlanConfiguration(json).effectiveContainers();

        assertThat(containers.getFirst().dockerFlags()).isEqualTo(flags);
        assertThat(containers.getLast().dockerFlags()).as("a container without flags uses the exercise's").isNull();
        assertThat(json).as("only the fields a container sets are written").doesNotContain("cpuCount").doesNotContain("memorySwap");
    }

    @Test
    void testKeepsContainersOfMultiContainerConfiguration() throws Exception {
        var tests = new BuildContainerDTO("student_tests", DOCKER_IMAGE, List.of(phase("test")));
        var lint = new BuildContainerDTO("lint", "ghcr.io/example/lint:latest", List.of(phase("checkstyle")));
        var json = new BuildPlanPhasesDTO(null, null, List.of(tests, lint)).toBuildPlanConfiguration();

        var containers = BuildPlanPhasesDTO.fromBuildPlanConfiguration(json).effectiveContainers();

        assertThat(containers).extracting(BuildContainerDTO::name).containsExactly("student_tests", "lint");
        assertThat(containers).extracting(BuildContainerDTO::dockerImage).containsExactly(DOCKER_IMAGE, "ghcr.io/example/lint:latest");
    }

    @Test
    void testAllPhasesFlattensPhasesOfEveryContainer() throws Exception {
        var tests = new BuildContainerDTO("student_tests", DOCKER_IMAGE, List.of(phase("compile"), phase("test")));
        var lint = new BuildContainerDTO("lint", "ghcr.io/example/lint:latest", List.of(phase("checkstyle")));
        var json = new BuildPlanPhasesDTO(null, null, List.of(tests, lint)).toBuildPlanConfiguration();

        var phases = BuildPlanPhasesDTO.fromBuildPlanConfiguration(json).allPhases();

        assertThat(phases).extracting(BuildPhaseDTO::name).containsExactly("compile", "test", "checkstyle");
    }

    @Test
    void testAllPhasesReturnsPhasesOfLegacyConfiguration() throws Exception {
        var json = new BuildPlanPhasesDTO(List.of(phase("compile"), phase("test")), DOCKER_IMAGE).toBuildPlanConfiguration();

        assertThat(BuildPlanPhasesDTO.fromBuildPlanConfiguration(json).allPhases()).extracting(BuildPhaseDTO::name).containsExactly("compile", "test");
    }

    @Test
    void testAllPhasesIsEmptyForBlankConfiguration() throws Exception {
        assertThat(BuildPlanPhasesDTO.fromBuildPlanConfiguration(null).allPhases()).isEmpty();
    }

    @Test
    void testReturnsNoContainersForBlankConfiguration() throws Exception {
        assertThat(BuildPlanPhasesDTO.fromBuildPlanConfiguration(null).effectiveContainers()).isEmpty();
        assertThat(BuildPlanPhasesDTO.fromBuildPlanConfiguration("  ").effectiveContainers()).isEmpty();
        assertThat(BuildPlanPhasesDTO.fromBuildPlanConfiguration("{}").effectiveContainers()).isEmpty();
    }

    @Test
    void testContainersTakePrecedenceOverLegacyPhases() {
        var container = new BuildContainerDTO("lint", "ghcr.io/example/lint:latest", List.of(phase("checkstyle")));
        var mixed = new BuildPlanPhasesDTO(List.of(phase("compile")), DOCKER_IMAGE, List.of(container));

        assertThat(mixed.effectiveContainers()).containsExactly(container);
    }

    @Test
    void testLegacyConfigurationSerializationOmitsContainers() throws Exception {
        var json = new BuildPlanPhasesDTO(List.of(phase("compile")), DOCKER_IMAGE).toBuildPlanConfiguration();

        assertThat(json).doesNotContain("containers");
    }

    private static String buildWidePhasesConfiguration(int phaseCount) {
        StringBuilder builder = new StringBuilder("{\"phases\":[");
        for (int i = 0; i < phaseCount; i++) {
            if (i > 0) {
                builder.append(',');
            }
            builder.append("{}");
        }
        builder.append("]}");
        return builder.toString();
    }
}
