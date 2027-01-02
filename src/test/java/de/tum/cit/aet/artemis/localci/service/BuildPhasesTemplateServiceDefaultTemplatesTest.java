package de.tum.cit.aet.artemis.localci.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ClassPathResource;

import de.tum.cit.aet.artemis.core.config.ProgrammingLanguageConfiguration;
import de.tum.cit.aet.artemis.core.service.ResourceLoaderService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.domain.StaticCodeAnalysisTool;
import de.tum.cit.aet.artemis.programming.dto.BuildPhaseDTO;
import de.tum.cit.aet.artemis.programming.service.MavenCentralMirrorService;

/**
 * Selects the shipped build phase templates for the features that LocalCI offers for Kotlin and Swift.
 * The real templates are read from the classpath, so that a missing or renamed template fails here and not when an instructor creates an exercise.
 */
@ExtendWith(MockitoExtension.class)
class BuildPhasesTemplateServiceDefaultTemplatesTest {

    @Mock
    private ProgrammingLanguageConfiguration programmingLanguageConfiguration;

    @Mock
    private ResourceLoaderService resourceLoaderService;

    private BuildPhasesTemplateService service;

    @BeforeEach
    void setUp() {
        when(resourceLoaderService.getResource(any(Path.class))).thenAnswer(invocation -> new ClassPathResource(invocation.<Path>getArgument(0).toString()));
        service = new BuildPhasesTemplateService(programmingLanguageConfiguration, resourceLoaderService, new BuildScriptProviderService(), new MavenCentralMirrorService());
    }

    private static List<String> names(List<BuildPhaseDTO> phases) {
        return phases.stream().map(BuildPhaseDTO::name).toList();
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void onlyShippedGradlePhaseCommandsCanUseThePreparedDaemon(boolean staticAnalysis) throws Exception {
        var phases = service.getBuildPlanPhasesFor(ProgrammingLanguage.JAVA, Optional.of(ProjectType.PLAIN_GRADLE), staticAnalysis, false);
        var settings = new ProgrammingExerciseBuildConfig();
        assertThat(LocalCITriggerService.usesPrewarmedGradleProfile(ProgrammingLanguage.JAVA, ProjectType.PLAIN_GRADLE, settings, phases)).isTrue();
        // The Go agent verifies the complete marked script. Keep its fixtures in sync with what the core actually sends.
        String script = new LocalCIBuildConfigurationService(new BuildScriptProviderService()).createBuildScriptFromActivePhases(settings, phases, true);
        String fixture = Files.readString(Path.of("src/buildagent/go/internal/gradle/testdata", staticAnalysis ? "standard-analysis.sh" : "standard.sh"));
        assertThat(script).isEqualTo(fixture.replace("#!/usr/bin/env bash\n", "#!/usr/bin/env bash\n# Artemis: use prewarmed Gradle\n"));
        settings.setTestCheckoutPath("/");
        settings.setAssignmentCheckoutPath("/assignment");
        settings.setSolutionCheckoutPath("solution");
        assertThat(LocalCITriggerService.usesPrewarmedGradleProfile(ProgrammingLanguage.JAVA, ProjectType.GRADLE_GRADLE, settings, phases)).isTrue();
        assertThat(LocalCITriggerService.usesPrewarmedGradleProfile(ProgrammingLanguage.JAVA, ProjectType.PLAIN_MAVEN, settings, phases)).isFalse();
        assertThat(LocalCITriggerService.usesPrewarmedGradleProfile(ProgrammingLanguage.JAVA, ProjectType.PLAIN_GRADLE, settings, List.of())).isFalse();

        var compile = phases.getFirst();
        var modified = new BuildPhaseDTO(compile.name(), compile.script() + "\nJAVA_TOOL_OPTIONS=-Xmx128m ./gradlew help", compile.condition(), compile.forceRun(),
                compile.resultPaths());
        assertThat(LocalCITriggerService.usesPrewarmedGradleProfile(ProgrammingLanguage.JAVA, ProjectType.PLAIN_GRADLE, settings, List.of(modified, phases.get(1)))).isFalse();
        settings.setSequentialTestRuns(true);
        assertThat(LocalCITriggerService.usesPrewarmedGradleProfile(ProgrammingLanguage.JAVA, ProjectType.PLAIN_GRADLE, settings, phases)).isFalse();
        settings.setSequentialTestRuns(false);
        settings.setAssignmentCheckoutPath("/");
        assertThat(LocalCITriggerService.usesPrewarmedGradleProfile(ProgrammingLanguage.JAVA, ProjectType.PLAIN_GRADLE, settings, phases)).isFalse();
        settings.setAssignmentCheckoutPath("assignment");
        settings.setTestCheckoutPath("tests");
        assertThat(LocalCITriggerService.usesPrewarmedGradleProfile(ProgrammingLanguage.JAVA, ProjectType.PLAIN_GRADLE, settings, phases)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void earlierSplitGradleCommandsStayUnchangedAndCannotBeMixedWithTunedPhases(boolean staticAnalysis) throws Exception {
        var settings = new ProgrammingExerciseBuildConfig();
        var phases = new ArrayList<BuildPhaseDTO>();
        phases.add(new BuildPhaseDTO("compile", "chmod +x ./gradlew\n./gradlew clean compileJava compileTestJava", null, false, List.of()));
        phases.add(new BuildPhaseDTO("test", "./gradlew test", null, false, List.of("**/test-results/test/*.xml")));
        if (staticAnalysis) {
            phases.add(new BuildPhaseDTO("static_code_analysis", "./gradlew check -x test", null, true, List.of()));
        }
        assertThat(LocalCITriggerService.usesPrewarmedGradleProfile(ProgrammingLanguage.JAVA, ProjectType.PLAIN_GRADLE, settings, phases)).isTrue();
        String script = new LocalCIBuildConfigurationService(new BuildScriptProviderService()).createBuildScriptFromActivePhases(settings, phases, true);
        String fixture = Files.readString(Path.of("src/buildagent/go/internal/gradle/testdata", staticAnalysis ? "split-analysis.sh" : "split.sh"));
        assertThat(script).isEqualTo(fixture.replace("#!/usr/bin/env bash\n", "#!/usr/bin/env bash\n# Artemis: use prewarmed Gradle\n"));
        assertThat(LocalCITriggerService.usesPrewarmedGradleProfile(ProgrammingLanguage.JAVA, ProjectType.PLAIN_GRADLE, settings, List.of(phases.getFirst()))).isFalse();
        var tuned = service.getBuildPlanPhasesFor(ProgrammingLanguage.JAVA, Optional.of(ProjectType.PLAIN_GRADLE), staticAnalysis, false);
        phases.set(1, tuned.get(1));
        assertThat(LocalCITriggerService.usesPrewarmedGradleProfile(ProgrammingLanguage.JAVA, ProjectType.PLAIN_GRADLE, settings, phases)).isFalse();
    }

    @Test
    void shouldSelectTheSequentialTemplateForKotlin() throws Exception {
        var phases = service.getBuildPlanPhasesFor(ProgrammingLanguage.KOTLIN, Optional.empty(), false, true);

        assertThat(names(phases)).containsExactly("compile_structural", "compile_behavior", "structural", "behavior");
        // the stage directories are the ones that the test repository of a sequential exercise contains
        assertThat(phases.get(2).script()).contains("cd \"structural\"");
        assertThat(phases.get(3).script()).contains("cd \"behavior\"");
        assertThat(phases.get(2).resultPaths()).isNotEmpty();
        assertThat(phases.get(3).resultPaths()).isNotEmpty();
    }

    @Test
    void shouldSelectTheRegularTemplateForKotlinWithoutSequentialTestRuns() throws Exception {
        var phases = service.getBuildPlanPhasesFor(ProgrammingLanguage.KOTLIN, Optional.empty(), false, false);

        assertThat(names(phases)).containsExactly("compile", "test");
    }

    @Test
    void shouldFallBackToPlainMavenForJavaSequentialTestRunsWithoutProjectType() throws Exception {
        var phases = service.getBuildPlanPhasesFor(ProgrammingLanguage.JAVA, Optional.empty(), false, true);

        assertThat(names(phases)).containsExactly("compile_structural", "compile_behavior", "structural", "behavior");
        assertThat(phases).isEqualTo(service.getBuildPlanPhasesFor(ProgrammingLanguage.JAVA, Optional.of(ProjectType.PLAIN_MAVEN), false, true));
    }

    @Test
    void shouldRunStructuralBeforeBehaviorTestsForGo() throws Exception {
        var phases = service.getBuildPlanPhasesFor(ProgrammingLanguage.GO, Optional.empty(), false, true);

        assertThat(names(phases)).containsExactly("build", "structural_tests", "behavior_tests");
    }

    @Test
    void shouldRunStructuralBeforeBehaviorTestsForCSharp() throws Exception {
        var phases = service.getBuildPlanPhasesFor(ProgrammingLanguage.C_SHARP, Optional.empty(), false, true);

        assertThat(names(phases)).containsExactly("build", "structural_tests", "behavior_tests");
    }

    @Test
    void shouldRunOnlyTheTestFileOfTheStageForRubySequentialTestRuns() throws Exception {
        var phases = service.getBuildPlanPhasesFor(ProgrammingLanguage.RUBY, Optional.empty(), false, true);

        assertThat(names(phases)).containsExactly("install_dependencies", "syntax_check", "structural_tests", "behavior_tests");
        // the rake task ignores TEST and would run every test file in both stages, which reports each test twice as a duplicate
        assertThat(phases.get(2).script()).contains("ruby -Itest test/test_structural.rb").doesNotContain("rake ci:test").doesNotContain("test_behavior");
        assertThat(phases.get(3).script()).contains("ruby -Itest test/test_behavior.rb").doesNotContain("rake ci:test").doesNotContain("test_structural");
    }

    @Test
    void shouldSelectTheStaticCodeAnalysisTemplateForSwift() throws Exception {
        var phases = service.getBuildPlanPhasesFor(ProgrammingLanguage.SWIFT, Optional.of(ProjectType.PLAIN), true, false);

        assertThat(names(phases)).containsExactly("setup", "compile", "test", "finalize", "static_code_analysis");
        var staticCodeAnalysis = phases.getLast();
        assertThat(staticCodeAnalysis.forceRun()).isTrue();
        assertThat(staticCodeAnalysis.script()).contains("swiftlint lint").contains("--reporter checkstyle");
        assertThat(staticCodeAnalysis.resultPaths()).containsExactly("target/swiftlint-result.xml");
        // the build agent only collects a file as static code analysis report if a tool recognizes its name
        assertThat(StaticCodeAnalysisTool.getToolByFilePattern("swiftlint-result.xml")).contains(StaticCodeAnalysisTool.SWIFTLINT);
    }

    @Test
    void shouldCollectTheReportsOfXCTestAndSwiftTestingForSwift() throws Exception {
        // an exercise whose build plans are recreated keeps its test repository, which may still contain XCTest tests that write tests.xml
        for (boolean staticAnalysis : List.of(false, true)) {
            var phases = service.getBuildPlanPhasesFor(ProgrammingLanguage.SWIFT, Optional.of(ProjectType.PLAIN), staticAnalysis, false);

            var test = phases.stream().filter(phase -> phase.name().equals("test")).findFirst().orElseThrow();
            assertThat(test.resultPaths()).hasSize(2);
            assertThat(test.resultPaths().get(0)).endsWith("/tests.xml");
            assertThat(test.resultPaths().get(1)).endsWith("/xunit-swift-testing.xml");
        }
    }

    @Test
    void shouldCollectTheReportsOfXCTestAndSwiftTestingForSequentialSwift() throws Exception {
        var phases = service.getBuildPlanPhasesFor(ProgrammingLanguage.SWIFT, Optional.of(ProjectType.PLAIN), false, true);

        for (String stage : List.of("structural", "behavior")) {
            var phase = phases.stream().filter(candidate -> candidate.name().equals(stage + "_tests")).findFirst().orElseThrow();
            // each report is renamed only if it exists, because a test repository has the tests of one framework only
            assertThat(phase.script()).contains("if [ -e xunit-swift-testing.xml ]; then mv xunit-swift-testing.xml " + stage + "-tests.xml; fi")
                    .contains("if [ -e tests.xml ]; then mv tests.xml " + stage + "-tests-xctest.xml; fi");
            assertThat(phase.resultPaths()).hasSize(2);
            assertThat(phase.resultPaths().get(0)).endsWith("/" + stage + "-tests.xml");
            assertThat(phase.resultPaths().get(1)).endsWith("/" + stage + "-tests-xctest.xml");
        }
    }

    @Test
    void shouldNotCopyTheSourcesOfTheTestRepositoryForSwift() throws Exception {
        // the test repository has no Sources directory, and a failing copy would fail every build, because the script stops at the first error
        for (boolean staticAnalysis : List.of(false, true)) {
            var phases = service.getBuildPlanPhasesFor(ProgrammingLanguage.SWIFT, Optional.of(ProjectType.PLAIN), staticAnalysis, false);

            assertThat(phases.getFirst().script()).doesNotContain("cp -R Sources");
        }
    }

    @Test
    void shouldSelectNoStaticCodeAnalysisPhaseForSwiftWithoutIt() throws Exception {
        var phases = service.getBuildPlanPhasesFor(ProgrammingLanguage.SWIFT, Optional.of(ProjectType.PLAIN), false, false);

        assertThat(names(phases)).containsExactly("setup", "compile", "test", "finalize");
    }
}
