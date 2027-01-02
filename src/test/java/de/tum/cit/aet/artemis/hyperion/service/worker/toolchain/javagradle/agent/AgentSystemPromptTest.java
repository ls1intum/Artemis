package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import de.tum.cit.aet.artemis.hyperion.protocol.ExerciseBrief.Mode;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationBuildTool;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.GenerationInput;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.GenerationResources;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.SandboxBuildCommands;

class AgentSystemPromptTest {

    private final AgentSystemPrompt prompts = new AgentSystemPrompt(new SandboxBuildCommands(new GenerationResources()));

    private static GenerationInput input(boolean hasDueDate) {
        return new GenerationInput(1, "de.example", null, hasDueDate, Set.of(), Set.of(), GenerationBuildTool.GRADLE);
    }

    @Test
    void statementPromptsKeepVisibleSeededChecksBoundAndHiddenChecksUnbound() {
        for (String prompt : Set.of(prompts.build(input(true), Mode.GENERATE), prompts.build(input(true), Mode.ADAPT),
                prompts.buildStage(input(true), GenerationStage.STATEMENT))) {
            assertThat(prompt).contains("Bind every visible server-seeded structural check exactly once on its owner task", "even when it carries zero weight or already",
                    "passes on the template", "Never bind AFTER_DUE_DATE tests").doesNotContain("or structural checks already satisfied by the template");
        }
    }

    @Test
    void singleOperationKeepsTestDesignSeparateFromLearnerWork() {
        assertThat(prompts.buildStage(input(false), GenerationStage.SPEC)).contains("one seam", "S1.P1:", "S1.P2:", "instructor grading tests", "static method exactly");
        assertThat(prompts.buildStage(input(false), GenerationStage.TESTS)).contains("actual arguments");
        assertThat(prompts.buildStage(input(false), GenerationStage.STATEMENT)).contains("explain or justify");
    }

    @Test
    void specificationDeclaresTheCompletedApiRatherThanAnIntermediateStarter() {
        assertThat(prompts.buildStage(input(false), GenerationStage.SPEC)).contains("completed solution", "enum constants");
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void singleLoopUsesGradleLayoutAndStableGradedTestNames(Mode mode) {
        String prompt = prompts.build(input(false), mode);

        assertThat(prompt)
                .contains("tests/test/<package path>", "tests/build.gradle", "DisplayNameGenerator.Simple.class", "@Policy(value = \"SecurityPolicy.yaml\")",
                        "tests/SecurityPolicy.yaml is managed by Artemis", "SECURITY BOUNDARY", "./gradlew", "Design an observable learner entry point", "Java 25", "JUnit Jupiter")
                .doesNotContain("Maven", "mvn ", "For an existing Ares 1 harness", "theFollowingClassesAreTestClasses");
        if (mode == Mode.ADAPT) {
            assertThat(prompt).contains("Edit only exercise-specific test sources required by the feedback; preserve all others.");
        }
        else {
            assertThat(prompt).contains("Replace only exercise-specific test source files.");
        }
    }

    @Test
    void reflectionGuidanceUsesTheInstalledAresApiOnlyInInstructorTests() {
        for (String prompt : Set.of(prompts.build(input(false), Mode.GENERATE), prompts.build(input(false), Mode.ADAPT), prompts.buildStage(input(false), GenerationStage.TESTS))) {
            assertThat(prompt).contains("de.tum.cit.ase.ares.api.util.ReflectionTestUtils", "getConstructor(getClazz(ownerName)", "invokeMethod(instance, getMethod(instance",
                    "Reflection belongs only in instructor tests", "Never import Ares into solution/ or template/",
                    "import JUnit there only in test classes the exercise asks students");
        }
    }

    @Test
    void adaptPromptBoundsInspectionAndKeepsTheExistingLayoutAuthoritative() {
        String adapt = prompts.build(input(false), Mode.ADAPT);
        String generate = prompts.build(input(false), Mode.GENERATE);

        assertThat(adapt)
                .contains("1. Read `problem-statement.md` and only the files the feedback names.", "2. Call `verify` once before editing", "3. Make the edits.",
                        "4. Call `verify`, then `submit`.", "Do not read the Gradle harness, the wrapper, or the Ares structural providers",
                        "Spend at most about a quarter of your steps on inspection before the first edit.",
                        "The existing layout and package are authoritative; keep every file where it is.")
                .doesNotContain("Read the existing Gradle harness to learn its source layout");
        assertThat(generate).contains("Read the existing Gradle harness to learn its source layout, package, and expected test filenames")
                .doesNotContain("The existing layout and package are authoritative", "Call `verify` once before editing");
    }

    @ParameterizedTest
    @EnumSource(GenerationStage.class)
    void stagedPromptsExposeOnlyTheRelevantBuildGuidance(GenerationStage stage) {
        String prompt = prompts.buildStage(input(false), stage);

        assertThat(prompt).contains("SECURITY BOUNDARY", "Design an observable learner entry point", "Call `submit` by itself").doesNotContain("Maven", "mvn ");
        if (stage == GenerationStage.TESTS) {
            assertThat(prompt).contains("DisplayNameGenerator.Simple.class", "tests/build.gradle", "write_files", "Combine two admitted boundaries", "guaranteed precondition",
                    "narrowed before validation", "65536", "surrounding whitespace", "three decimal places", "assert the intended size immediately before the call",
                    "equal values in distinct objects", "premature rounding");
        }
        else {
            assertThat(prompt).doesNotContain("DisplayNameGenerator.Simple.class");
        }
    }

    @Test
    void mavenExercisesNameTheirOwnToolHarnessAndPhases() {
        var maven = new GenerationInput(1, "de.example", null, false, Set.of(), Set.of(), GenerationBuildTool.MAVEN);
        for (String prompt : List.of(prompts.build(maven, Mode.GENERATE), prompts.build(maven, Mode.ADAPT), prompts.buildStage(maven, GenerationStage.TESTS))) {
            assertThat(prompt).doesNotContain("Gradle", "gradlew", "build.gradle").contains("Maven");
        }
        assertThat(prompts.build(maven, Mode.GENERATE)).contains("Build tool: Maven (Java)", "mvn -B test", "tests/pom.xml", "**/target/surefire-reports/*.xml",
                "Read the existing Maven harness to learn its source layout");
        assertThat(prompts.build(maven, Mode.ADAPT)).contains("Do not read the Maven harness (pom.xml), or the Ares structural providers");
    }

    @Test
    void hiddenTestGuidanceTracksTheImmutableDueDateCapability() {
        assertThat(prompts.buildStage(input(false), GenerationStage.TESTS)).contains("Every Testing Strategy hidden-variant cell must be `no`");
        assertThat(prompts.buildStage(input(true), GenerationStage.TESTS)).contains("configured due date", "additional `AFTER_DUE_DATE` witness");
    }

    @Test
    void theServerOwnsTheDiagramDecisionAndTheStatementStageReceivesItsRule() throws IOException {
        String rule = normalizeWhitespace(AgentSystemPrompt.DIAGRAM_REQUIREMENT_RULE);

        assertThat(prompts.buildStage(input(false), GenerationStage.SPEC)).doesNotContain("`## Diagram`:").contains("Artemis decides from the Design table and Public API");
        assertThat(normalizeWhitespace(prompts.buildStage(input(false), GenerationStage.STATEMENT))).contains(rule, "The handoff states whether this exercise requires a diagram.");
        try (InputStream input = new GenerationResources().getResource(Path.of("templates/hyperion/style/final-statement.md")).getInputStream()) {
            assertThat(normalizeWhitespace(new String(input.readAllBytes(), StandardCharsets.UTF_8))).contains(rule);
        }
        try (InputStream input = new GenerationResources().getResource(Path.of("templates/hyperion/style/spec.md")).getInputStream()) {
            assertThat(new String(input.readAllBytes(), StandardCharsets.UTF_8)).doesNotContain("## Diagram");
        }
    }

    private static String normalizeWhitespace(String text) {
        return text.replaceAll("\\s+", " ");
    }

    @Test
    void theTestableStudentCodeRuleIsOneTextAcrossTheSpecificationPromptAndTheStyleGuides() throws IOException {
        String rule = normalizeWhitespace(AgentSystemPrompt.TESTABLE_STUDENT_CODE_RULE);

        assertThat(normalizeWhitespace(prompts.buildStage(input(false), GenerationStage.SPEC))).contains(rule);
        for (String guide : List.of("spec.md", "tests.md")) {
            try (InputStream input = new GenerationResources().getResource(Path.of("templates/hyperion/style/" + guide)).getInputStream()) {
                assertThat(normalizeWhitespace(new String(input.readAllBytes(), StandardCharsets.UTF_8))).as(guide).contains(rule);
            }
        }
    }
}
