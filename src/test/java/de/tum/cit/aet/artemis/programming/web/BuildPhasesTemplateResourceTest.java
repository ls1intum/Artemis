package de.tum.cit.aet.artemis.programming.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.localci.dto.BuildPhasesTemplateDTO;
import de.tum.cit.aet.artemis.localci.service.BuildPhasesTemplateService;
import de.tum.cit.aet.artemis.localci.web.BuildPhasesTemplateResource;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationLocalCILocalVCTest;

class BuildPhasesTemplateResourceTest extends AbstractSpringIntegrationLocalCILocalVCTest {

    private static final String TEST_PREFIX = "buildphasesintegration";

    private static final String C_DOCKER_IMAGE = "ls1tum/artemis-c-minimal-docker:1.0.0";

    private static final String FACT_DOCKER_IMAGE = "ls1tum/artemis-fact-minimal-docker:1.1.0";

    @Autowired
    private UserUtilService userUtilService;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 0, 0, 0, 1);
    }

    private record TestProvider(String templateKey, int expectedPhases) {
    }

    private static Stream<Arguments> templateProvider() {
        // @formatter:off
        return Stream.of(
            new TestProvider("JAVA/PLAIN_GRADLE?examMode=false", 2),
            new TestProvider("JAVA/PLAIN_GRADLE?sequentialRuns=true&examMode=false", 3),
            new TestProvider("JAVA/PLAIN_GRADLE?staticAnalysis=true&examMode=false", 3),
            new TestProvider("JAVA/PLAIN_MAVEN?examMode=false", 2),
            new TestProvider("JAVA/PLAIN_MAVEN?sequentialRuns=true&examMode=false", 4),
            new TestProvider("JAVA/PLAIN_MAVEN?staticAnalysis=true&examMode=false", 3),
            new TestProvider("JAVA/MAVEN_BLACKBOX?examMode=false", 8),
            new TestProvider("JAVA/MAVEN_BLACKBOX?staticAnalysis=true&examMode=false", 9),
            new TestProvider("ASSEMBLER?examMode=false", 5),
            new TestProvider("C/FACT?examMode=false", 3),
            new TestProvider("C/GCC?examMode=false", 4),
            new TestProvider("C/GCC?staticAnalysis=true&examMode=false", 5),
            new TestProvider("KOTLIN?examMode=false", 2),
            new TestProvider("KOTLIN?sequentialRuns=true&examMode=false", 4),
            new TestProvider("VHDL?examMode=false", 4),
            new TestProvider("HASKELL?examMode=false", 2),
            new TestProvider("HASKELL?sequentialRuns=true&examMode=false", 3),
            new TestProvider("OCAML?examMode=false", 3),
            new TestProvider("SWIFT/PLAIN?examMode=false", 4),
            new TestProvider("SWIFT/PLAIN?staticAnalysis=true&examMode=false", 5),
            new TestProvider("PYTHON?examMode=false", 2),
            new TestProvider("PYTHON?sequentialRuns=true&examMode=false", 3),
            new TestProvider("PYTHON?staticAnalysis=true&examMode=false", 3)
        ).map(provider -> Arguments.of(provider.templateKey(), provider.expectedPhases()));
        // @formatter:on
    }

    @Test
    void refusesUnauthenticatedTemplateRequests() throws Exception {
        request.get("/api/localci/phases/templates/JAVA/PLAIN_GRADLE?examMode=false", HttpStatus.UNAUTHORIZED, String.class);
    }

    @Test
    void returnsThePreparedImageAndTheFallbackForContainersWithoutAnImage() throws Exception {
        var service = mock(BuildPhasesTemplateService.class);
        var project = Optional.of(ProjectType.PLAIN_GRADLE);
        when(service.getBuildPlanPhasesFor(ProgrammingLanguage.JAVA, project, false, false)).thenReturn(List.of());
        when(service.getTemplateDockerImageFor(ProgrammingLanguage.JAVA, project, false, false)).thenReturn("java-gradle");
        when(service.getDefaultDockerImageFor(ProgrammingLanguage.JAVA, project)).thenReturn("java");

        var response = new BuildPhasesTemplateResource(service).getBuildPhasesTemplate(ProgrammingLanguage.JAVA, project, false, false, false);
        assertThat(response.getBody()).isEqualTo(new BuildPhasesTemplateDTO(List.of(), "java-gradle", "java"));
    }

    @ParameterizedTest
    @MethodSource("templateProvider")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetBuildPhasesTemplateFile(String templateKey, int expectedPhases) throws Exception {
        BuildPhasesTemplateDTO buildPlanPhases = request.get("/api/localci/phases/templates/" + templateKey, HttpStatus.OK, BuildPhasesTemplateDTO.class);
        assertThat(buildPlanPhases).isNotNull();
        assertBuildPlanPhasesAreCorrect(buildPlanPhases, expectedPhases);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetNonExistingBuildPhasesTemplateFile() throws Exception {
        request.get("/api/localci/phases/templates/JAVA/PLAIN_GRADLE?staticAnalysis=true&sequentialRuns=true&examMode=true", HttpStatus.NOT_FOUND, String.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testFactTemplateUsesConfiguredDockerImage() throws Exception {
        BuildPhasesTemplateDTO buildPlanPhases = request.get("/api/localci/phases/templates/C/FACT?examMode=false", HttpStatus.OK, BuildPhasesTemplateDTO.class);
        assertThat(buildPlanPhases).isNotNull();
        assertThat(buildPlanPhases.dockerImage()).isEqualTo(FACT_DOCKER_IMAGE);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGccTemplateUsesConfiguredDockerImage() throws Exception {
        BuildPhasesTemplateDTO buildPlanPhases = request.get("/api/localci/phases/templates/C/GCC?examMode=true", HttpStatus.OK, BuildPhasesTemplateDTO.class);
        assertThat(buildPlanPhases).isNotNull();
        assertThat(buildPlanPhases.dockerImage()).isEqualTo(C_DOCKER_IMAGE);
    }

    @ParameterizedTest
    @ValueSource(strings = { "PYTHON?examMode=false", "PYTHON?sequentialRuns=true&examMode=false", "PYTHON?staticAnalysis=true&examMode=false" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testPythonTemplatesOnlyCollectOfficialTestDirectories(String templateKey) throws Exception {
        BuildPhasesTemplateDTO buildPlanPhases = request.get("/api/localci/phases/templates/" + templateKey, HttpStatus.OK, BuildPhasesTemplateDTO.class);
        assertThat(buildPlanPhases).isNotNull();
        var pytestScripts = buildPlanPhases.phases().stream().map(phase -> phase.script()).filter(script -> script.startsWith("pytest")).toList();
        assertThat(pytestScripts).isNotEmpty();
        // A bare "pytest" would also collect test files and conftest.py from the student submission in the "assignment" directory
        // The default template runs both directories in one call, the sequential template runs one directory per phase
        assertThat(pytestScripts).allSatisfy(script -> assertThat(script).containsPattern("^pytest (structural behavior|structural/\\*|behavior/\\*) "));
        assertThat(pytestScripts).anyMatch(script -> script.contains("structural"));
        assertThat(pytestScripts).anyMatch(script -> script.contains("behavior"));
    }

    void assertBuildPlanPhasesAreCorrect(BuildPhasesTemplateDTO buildPlanPhases, int expectedPhases) {
        assertThat(buildPlanPhases.dockerImage()).isNotNull();
        assertThat(buildPlanPhases.fallbackDockerImage()).isEqualTo(buildPlanPhases.dockerImage());
        assertThat(buildPlanPhases.phases()).hasSize(expectedPhases);
        for (var phase : buildPlanPhases.phases()) {
            assertThat(phase.name()).isNotBlank();
            assertThat(phase.script()).isNotBlank();
        }
    }

    @Autowired
    private de.tum.cit.aet.artemis.core.service.ResourceLoaderService resourceLoaderService;

    @Autowired
    private de.tum.cit.aet.artemis.localci.service.BuildScriptProviderService buildScriptProviderService;

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void malformedAdministratorTemplateReturnsNotFound() throws Exception {
        Object original = org.springframework.test.util.ReflectionTestUtils.getField(resourceLoaderService, "templateFileSystemPath");
        String filename = buildScriptProviderService.buildTemplateName(java.util.Optional.of(de.tum.cit.aet.artemis.programming.domain.ProjectType.PLAIN_GRADLE), true, true,
                "yaml");
        var file = tempPath.resolve("templates/phases/java").resolve(filename);
        java.nio.file.Files.createDirectories(file.getParent());
        org.apache.commons.io.FileUtils.writeStringToFile((file).toFile(), "phases: not-a-list", java.nio.charset.StandardCharsets.UTF_8);
        try {
            org.springframework.test.util.ReflectionTestUtils.setField(resourceLoaderService, "templateFileSystemPath", java.util.Optional.of(tempPath));
            request.performMvcRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/localci/phases/templates/JAVA/PLAIN_GRADLE")
                    .param("staticAnalysis", "true").param("sequentialRuns", "true").param("examMode", "false"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(""));
        }
        finally {
            org.springframework.test.util.ReflectionTestUtils.setField(resourceLoaderService, "templateFileSystemPath", original);
        }
    }

}
