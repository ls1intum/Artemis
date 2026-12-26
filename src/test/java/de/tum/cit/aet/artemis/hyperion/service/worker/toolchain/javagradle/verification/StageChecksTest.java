package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.aiworker.dto.SandboxExecResultDTO;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationBuildTool;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.FakeInteractiveSandbox;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.GenerationInput;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.agent.AgentSystemPrompt;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.agent.GenerationStage;

/**
 * Unit tests for the mechanical per-stage gates of the SPEC, TESTS and STATEMENT stages. The differential ({@link DifferentialVerifier}) is mocked throughout; its own
 * build-and-parse behaviour is covered by {@code DifferentialVerifierTest}.
 */
class StageChecksTest {

    /** Serves canned {@code cat}/{@code diff} output; every other command succeeds with empty output. */
    private static final class FakeSandbox extends FakeInteractiveSandbox {

        /** Defaults to a gate-valid specification: every later stage re-checks SPEC.md, so a broken default would mask each stage's own logic. */
        private String spec = specWithDesign("| Calculator | computes | stubbed |\n");

        private String testPlanJson;

        private String problemStatement = "# Title\n\nDo the thing.";

        /**
         * Output of the type-declaration probe (find/grep), keyed by whether the probed repo path contains "solution" or "template". The probe answers per type, because the
         * template gate asks two opposite questions of the same helper: "is this student-created type absent?" and "is this supplied/stubbed scaffold type present?".
         */
        private String solutionFindOutput = "";

        private String templateFindOutput = "";

        /** Whether the template ships the specification's supplied/stubbed scaffold. False models the empty starter repository the scaffold gate must reject. */
        private boolean templateShipsScaffold = true;

        /** The specification the workspace was built against: files on disk do not change when the live SPEC.md is edited after approval. */
        private java.util.function.Supplier<String> builtAgainstSpec = () -> spec;

        /** Stable work markers found in the template; the default matches the default specification's sole S1 seam. */
        private String templateTodoOutput = "TODO:";

        private Map<String, String> templateRepositoryFiles = Map.of();

        private Map<String, String> solutionRepositoryFiles = Map.of();

        /** {@code diff -rq} exit code; 1 means the trees differ (the expected, healthy case). */
        private int diffExitCode = 1;

        /**
         * Answers a single type-declaration probe. The configured payload wins when it names the probed type; otherwise a healthy repository is modelled, where the template
         * ships the specification's supplied/stubbed scaffold and the solution ships everything.
         */
        private String declarationProbe(String[] command, boolean solutionRepo) {
            String type = probedType(command);
            String payload = solutionRepo ? solutionFindOutput : templateFindOutput;
            if (type == null) {
                return payload;
            }
            if (payload.contains(type)) {
                return payload;
            }
            if (solutionRepo) {
                return "";
            }
            String effective = builtAgainstSpec.get();
            boolean scaffoldType = StageChecks.specScaffoldTypes(effective == null ? "" : effective).contains(type);
            return templateShipsScaffold && scaffoldType ? "/workspace/template/src/" + type + ".java" : "";
        }

        /** The bare type name a {@code find -name Type.*} or declaration {@code grep} is asking about. */
        private static String probedType(String[] command) {
            for (int index = 0; index < command.length - 1; index++) {
                if ("-name".equals(command[index]) && command[index + 1].endsWith(".*")) {
                    return command[index + 1].substring(0, command[index + 1].length() - 2);
                }
            }
            for (String argument : command) {
                java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\\|record\\|trait\\|struct\\|protocol\\)\\[\\[:space:]]\\+(\\w+)").matcher(argument);
                if (matcher.find()) {
                    return matcher.group(1);
                }
            }
            return null;
        }

        @Override
        protected String rootFileContent(String path) {
            return switch (path) {
                case "/workspace/SPEC.md" -> spec;
                case "/workspace/test-plan.json" -> testPlanJson;
                case "/workspace/problem-statement.md" -> problemStatement;
                default -> super.rootFileContent(path);
            };
        }

        @Override
        protected SandboxExecResultDTO respond(String[] command) {
            if (command.length >= 2 && "cat".equals(command[0])) {
                String path = command[1];
                if (path.endsWith("SPEC.md")) {
                    return spec == null ? new SandboxExecResultDTO(1, "", "no such file", false) : new SandboxExecResultDTO(0, spec, "", false);
                }
                if (path.endsWith("test-plan.json")) {
                    return testPlanJson == null ? new SandboxExecResultDTO(1, "", "no such file", false) : new SandboxExecResultDTO(0, testPlanJson, "", false);
                }
                if (path.endsWith("problem-statement.md")) {
                    return problemStatement == null ? new SandboxExecResultDTO(1, "", "no such file", false) : new SandboxExecResultDTO(0, problemStatement, "", false);
                }
            }
            if (command.length >= 1 && "diff".equals(command[0])) {
                return new SandboxExecResultDTO(diffExitCode, "", "", false);
            }
            if (command.length >= 2 && "find".equals(command[0])) {
                return new SandboxExecResultDTO(0, declarationProbe(command, command[1].contains("solution")), "", false);
            }
            if (command.length >= 2 && "grep".equals(command[0])) {
                if (java.util.Arrays.stream(command).anyMatch(argument -> argument.contains("TODO"))) {
                    return new SandboxExecResultDTO(0, templateTodoOutput, "", false);
                }
                boolean solutionRepo = java.util.Arrays.stream(command).anyMatch(argument -> argument.contains("/solution"));
                return new SandboxExecResultDTO(0, declarationProbe(command, solutionRepo), "", false);
            }
            return new SandboxExecResultDTO(0, "", "", false);
        }

        @Override
        public TarArchiveInputStream copyOut(String sessionId, String path) {
            if (path.equals("/workspace/solution") && !solutionRepositoryFiles.isEmpty()) {
                return ReportTarFixtures.tar("solution", solutionRepositoryFiles.entrySet().stream()
                        .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().getBytes(StandardCharsets.UTF_8))));
            }
            if (!path.equals("/workspace/template")) {
                return super.copyOut(sessionId, path);
            }
            return templateRepositoryFiles.isEmpty() ? null
                    : ReportTarFixtures.tar("template", templateRepositoryFiles.entrySet().stream()
                            .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().getBytes(StandardCharsets.UTF_8))));
        }
    }

    /** A complete, gate-valid SPEC.md whose '## Design' table carries the given data rows; every stage re-checks the spec, so a partial fixture would fail that check. */
    private static String specWithDesign(String designRows) {
        String ownerType = designRows.split("\\|")[1].strip();
        String publicApi = java.util.Arrays.stream(designRows.lines().toArray(String[]::new)).filter(line -> line.startsWith("|")).map(line -> line.split("\\|")[1].strip())
                .map(StageChecksTest::publicApiFor).collect(java.util.stream.Collectors.joining("\n"));
        return """
                # Exercise

                ## Rules
                - R1: computes a result from the input.

                ## Worked Examples
                | Rules | Input | Expected |
                |-------|-------|----------|
                | R1 | 2 | 4 |
                | R1 | 3 | 9 |

                ## Design
                | Type | Role | Template status |
                |------|------|-----------------|
                """ + designRows + """

                ## Public API
                %s

                ## Testing Strategy
                | Seam | Owner type | Observable responsibility | Weight | Hidden variant |
                |------|------------|------------|--------|----------------|
                | S1 | %s | typical; zero | 3 | no |

                ## Contract Risk Inventory
                | Seam | Rules | Admitted partitions | Excluded inputs |
                |------|-------|---------------------|-----------------|
                | S1 | R1 | S1.P1: typical, zero, negative, and int extrema | none |

                ## Diagram
                no — single-class exercise
                """.formatted(publicApi, ownerType);
    }

    private static String publicApiFor(String type) {
        return """
                ### %s
                ```java
                public class %s {
                    public int calculate(int input);
                }
                ```
                """.formatted(type, type);
    }

    private DifferentialVerifier verifier;

    private StageChecks service;

    private FakeSandbox sandbox;

    private GenerationInput exercise;

    private ApprovedSpecRegistry approvedSpecs;

    @BeforeEach
    void setUp() {
        verifier = mock(DifferentialVerifier.class);
        approvedSpecs = new ApprovedSpecRegistry();
        service = new StageChecks(verifier, approvedSpecs, true);
        sandbox = new FakeSandbox();
        sandbox.builtAgainstSpec = () -> approvedSpecs.approved("s").orElseGet(() -> sandbox.spec);
        exercise = new GenerationInput(0, "", null, false, Set.of(), Set.of(), GenerationBuildTool.GRADLE);
    }

    private StageCheckResult check(GenerationStage stage) {
        return check(stage, null);
    }

    private StageCheckResult check(GenerationStage stage, AgentVerifyReport lastTestsReport) {
        return check(stage, lastTestsReport, Set.of());
    }

    private StageCheckResult check(GenerationStage stage, AgentVerifyReport lastTestsReport, Set<String> seededStructuralTestNames) {
        SeededStructuralTests structuralTests = seededStructuralTestNames.isEmpty() ? SeededStructuralTests.EMPTY
                : new SeededStructuralTests(seededStructuralTestNames, Map.of("test/de/tum/cit/aet/artemis/TrustedStructuralTest.java", "// server-owned test fixture"));
        return service.check(stage, sandbox, "s", exercise, Map.of(), lastTestsReport, structuralTests);
    }

    @Test
    void largeSpecificationUsesTheCompleteArchiveAtItsGate() {
        sandbox.spec += "\n" + "Additional contract explanation.\n".repeat(2_000);
        assertThat(sandbox.spec.length()).isGreaterThan(50_000);

        assertThat(check(GenerationStage.SPEC).passed()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = { "given", "stubbed" })
    void qualifiedSuppliedAndStubbedRowsFailAtTheNamingGateBeforePublicApiParsing(String status) {
        String validSpec = specWithDesign("| Learner | computes | stubbed |\n| Calculator | support | " + status + " |\n");
        sandbox.spec = validSpec.replace("| Calculator |", "| de.test.Calculator |");

        StageCheckResult rejected = check(GenerationStage.SPEC);

        assertThat(rejected.passed()).isFalse();
        assertThat(rejected.specificationCheck()).isEqualTo(StageCheckResult.SpecificationCheck.TYPE_NAMES);
        assertThat(approvedSpecs.approved("s")).isEmpty();

        sandbox.spec = validSpec;
        assertThat(check(GenerationStage.SPEC).passed()).isTrue();
    }

    @Test
    void specGateRejectsAnOwnershipMarkerThatThePublicApiParserCannotAttach() {
        sandbox.spec = specWithDesign("| Calculator | calculate a result | stubbed |\n").replace("public int calculate(int input);",
                "public int calculate(int input); // /** @studentCreates */ learner adds the declaration");

        StageCheckResult result = check(GenerationStage.SPEC);

        assertThat(result.passed()).isFalse();
        assertThat(result.observation()).contains("@studentCreates", "constructor or method", "complete final signature");
        assertThat(approvedSpecs.approved("s")).isEmpty();
    }

    @Test
    void validateArtifactWrite_rejectsAStudentCreatedTypeDeclarationInTheTemplate() {
        approvedSpecs.approve("s", specWithDesign("| FuelStrategy | designed by students | student-creates |\n"));

        assertThat(service.validateArtifactWrite("s", "template/src/FuelStrategy.java", "public interface FuelStrategy { double compute(double input); }"))
                .hasValueSatisfying(message -> assertThat(message).contains("FuelStrategy").contains("Do not restore or pre-create"));
        assertThat(service.validateArtifactWrite("s", "solution/src/FuelStrategy.java", "public interface FuelStrategy {}")).isEmpty();
        assertThat(service.validateArtifactWrite("s", "template/src/Spacecraft.java", "public class Spacecraft { // TODO: create strategy\n}")).isEmpty();
        assertThat(service.validateArtifactWrite("s", "SPEC.md", sandbox.spec)).hasValueSatisfying(message -> assertThat(message).contains("read-only"));
    }

    @Test
    void restoresFrozenSpecificationLargerThanTheSandboxArgumentLimitThroughArchiveTransfer() {
        String approved = "# Frozen specification\n" + "boundary ä\n".repeat(15_000);
        assertThat(approved.getBytes(StandardCharsets.UTF_8)).hasSizeGreaterThan(128 * 1024);
        approvedSpecs.approve("large", approved);
        var files = new FakeInteractiveSandbox().withFile("/workspace/SPEC.md", "tampered");

        assertThat(service.restoreApprovedSpecAfterCommand(files, "large")).isPresent();
        assertThat(files.files()).containsEntry("/workspace/SPEC.md", approved);
        assertThat(service.restoreApprovedSpecAfterCommand(files, "large")).isEmpty();
        assertThat(files.executedCommands()).noneMatch(command -> command.contains("base64"));
    }

    @Test
    void restoreApprovedSpecAfterCommand_restoresAnOutOfBandShellMutation() {
        approvedSpecs.approve("s", specWithDesign("| FuelStrategy | designed by students | student-creates |\n"));
        sandbox.spec = "tampered";

        assertThat(service.restoreApprovedSpecAfterCommand(sandbox, "s"))
                .hasValueSatisfying(message -> assertThat(message).contains("changed read-only SPEC.md").contains("restored the approved specification"));
    }

    @Test
    void approvedOwnershipViolationAfterCommand_detectsAnOutOfBandTemplateArtifact() {
        approvedSpecs.approve("s", specWithDesign("| FuelStrategy | designed by students | student-creates |\n"));
        sandbox.templateFindOutput = "/workspace/template/src/FuelStrategy.java";

        assertThat(service.approvedOwnershipViolationAfterCommand(sandbox, "s"))
                .hasValueSatisfying(message -> assertThat(message).contains("FuelStrategy.java").contains("reflection").contains("delete_file/edit_file"));
    }

    @Test
    void productionServiceRejectsCandidateAuthoredSpecAuthorityOutsideTheSpecStage() {
        service = new StageChecks(verifier, approvedSpecs);
        sandbox.spec = specWithDesign("| CandidatePolicy | candidate authority | student-creates |\n");

        StageCheckResult result = check(GenerationStage.TESTS);

        assertThat(result.passed()).isFalse();
        assertThat(result.observation()).contains("unapproved SPEC.md", "cannot define grading authority", "dedicated SPEC stage");
        verifyNoInteractions(verifier);
    }

    @Test
    void structuredTablesKeepTheirSectionBoundariesAndCellNormalization() {
        String spec = """
                ## Design
                | Type | Description | Status |
                | :--- | --- | ---: |
                | `Owner` | unused | **student‑creates**
                ## Testing Strategy
                | Seam | Owner | Responsibility | Extra | Weight | Hidden |
                | --- | --- | --- | --- | --- | --- |
                | **S1** | `Owner` | **observable work** | ignored | `3` | **YES**
                ## Contract Risk Inventory
                | Seam | Rules | Partitions |
                | --- | --- | --- |
                | `S1` | **R1** | S1.P1: ordinary values
                | S2 |
                ## Other
                | ignored | ignored | ignored |
                """;

        assertThat(StageChecks.designTableRows(spec)).containsExactly(new StageChecks.DesignRow("Owner", "student-creates"));
        assertThat(StageChecks.testingStrategyRows(spec)).containsExactly(new StageChecks.TestingStrategyRow("S1", "Owner", "observable work", "3", "yes"));
        assertThat(StageChecks.riskInventoryRows(spec)).containsExactly(new StageChecks.RiskInventoryRow("S1", "R1", "S1.P1: ordinary values"),
                new StageChecks.RiskInventoryRow("S2", "", ""));
    }

    @Test
    void structuredTablesIgnoreRowsUntilTheHeaderSeparator() {
        String spec = """
                ## Design
                | Type | Status |
                | Owner | given |
                ## Testing Strategy
                | Seam | Owner | Responsibility | Weight | Hidden |
                | S1 | Owner | work | 3 | yes |
                ## Contract Risk Inventory
                | Seam | Rules | Partitions |
                | S1 | R1 | S1.P1: ordinary values |
                """;

        assertThat(StageChecks.designTableRows(spec)).isEmpty();
        assertThat(StageChecks.testingStrategyRows(spec)).isEmpty();
        assertThat(StageChecks.riskInventoryRows(spec)).isEmpty();
        assertThat(StageChecks.designTableRows("## Other\n| --- |\n| Owner | given |")).isEmpty();
    }

    @Test
    void testingStrategyDoesNotInferWeightFromAnotherColumn() {
        String spec = """
                ## Testing Strategy
                | Seam | Owner | Responsibility | Hidden |
                | --- | --- | --- | --- |
                | S1 | Owner | 3 | yes |
                """;

        assertThat(StageChecks.testingStrategyRows(spec)).containsExactly(new StageChecks.TestingStrategyRow("S1", "Owner", "3", "", "yes"));
    }

    @Nested
    class Tests {

        private AgentVerifyReport report(boolean solutionPassed, boolean templateFailed) {
            return new AgentVerifyReport(5, solutionPassed, solutionPassed ? List.of() : List.of("testFoo"), 5, true, templateFailed, List.of(), List.of("testFoo"), List.of(),
                    List.of(), solutionPassed && templateFailed, solutionPassed && templateFailed ? List.of() : List.of("some blocking reason"));
        }

        @Test
        void aGivenDependencyReturnsToContractReviewWithoutChangingOwnershipOrTheStarter() {
            String spec = specWithDesign("| Player | context students create | student-creates |\n| Demo | supplied entry point | given |\n");
            approvedSpecs.approve("s", spec);
            sandbox.spec = spec;
            sandbox.templateRepositoryFiles = Map.of("src/Demo.java", "public class Demo { public int calculate(int input) { return new Player().calculate(input); } }");
            sandbox.solutionRepositoryFiles = Map.of("src/Player.java", "public class Player { public int calculate(int input) { return input; } }");
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report(true, false));

            StageCheckResult result = check(GenerationStage.TESTS);

            assertThat(result.contractRedesignRequired()).isTrue();
            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("Demo->Player", "Do not turn supplied support into extra learner TODOs");
            assertThat(approvedSpecs.approved("s")).contains(spec);
            assertThat(sandbox.spec).isEqualTo(spec);
        }

        @Test
        void aGivenCallToAnAbsentStudentCreatedMethodReturnsToContractReview() {
            String spec = specWithDesign("| Calculator | student work | stubbed |\n| Demo | supplied entry point | given |\n").replace("public class Calculator {",
                    "public class Calculator { /** @studentCreates */");
            approvedSpecs.approve("s", spec);
            sandbox.spec = spec;
            String demo = "package example; public class Demo { public int run() { return new Calculator().calculate(2); } }";
            sandbox.templateRepositoryFiles = Map.of("src/Demo.java", demo, "src/Calculator.java", "package example; public class Calculator {}");
            sandbox.solutionRepositoryFiles = Map.of("src/Demo.java", demo, "src/Calculator.java",
                    "package example; public class Calculator { public int calculate(int input) { return input * input; } }");
            AgentVerifyReport failed = new AgentVerifyReport(5, true, List.of(), List.of(), 0, false, false, List.of(), List.of(), List.of("testFoo"), List.of(), List.of(), false,
                    List.of("The starter cannot compile."), List.of(), "", """
                            /tmp/hyperion-verify.abc/assignment/src/Demo.java:1: error: cannot find symbol
                              symbol:   method calculate(int)
                              location: class example.Calculator
                            """);
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(failed);

            StageCheckResult result = check(GenerationStage.TESTS);

            assertThat(result.contractRedesignRequired()).isTrue();
            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("Demo->Calculator.calculate(int)", "specification review");
            assertThat(approvedSpecs.approved("s")).contains(spec);
            assertThat(sandbox.templateRepositoryFiles.get("src/Calculator.java")).doesNotContain("calculate");
        }

        @Test
        void aPartialSolutionCannotAuthorizeOwnershipRedesignWhenTheStarterCompiles() {
            String spec = specWithDesign("| Player | context students create | student-creates |\n| Demo | supplied entry point | given |\n");
            approvedSpecs.approve("s", spec);
            sandbox.spec = spec;
            sandbox.templateRepositoryFiles = Map.of("src/Demo.java", "public class Demo { public Player player; }");
            sandbox.solutionRepositoryFiles = Map.of("src/Player.java", "public class Player {}");
            assertThat(service.givenOwnershipConflict(sandbox, "s")).isPresent();
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report(false, false));

            assertThat(check(GenerationStage.TESTS).contractRedesignRequired()).isFalse();
            assertThat(approvedSpecs.approved("s")).contains(spec);
        }

        @Test
        void aFailingSolutionCannotHideTheOwnershipConflictThatPreventsStarterCompilation() {
            String spec = specWithDesign("| Player | context students create | student-creates |\n| Demo | supplied entry point | given |\n");
            approvedSpecs.approve("s", spec);
            sandbox.spec = spec;
            sandbox.templateRepositoryFiles = Map.of("src/Demo.java", "public class Demo { public Player player; }");
            sandbox.solutionRepositoryFiles = Map.of("src/Player.java", "public class Player {}");
            AgentVerifyReport failed = new AgentVerifyReport(5, false, List.of("testFoo"), 0, false, false, List.of(), List.of("testFoo"), List.of(), List.of(), false,
                    List.of("The starter cannot compile its given type."));
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(failed);

            StageCheckResult result = check(GenerationStage.TESTS);

            assertThat(result.contractRedesignRequired()).isTrue();
            assertThat(result.passed()).isFalse();
            assertThat(result.report().solutionPassed()).isFalse();
            assertThat(result.observation()).contains("Demo->Player", "Do not turn supplied support into extra learner TODOs");
            assertThat(approvedSpecs.approved("s")).contains(spec);
            assertThat(sandbox.spec).isEqualTo(spec);
            assertThat(sandbox.templateRepositoryFiles).containsOnlyKeys("src/Demo.java");
        }

        @Test
        void passes_andCarriesTheReport_whenSolutionPassesAndTemplateFails_andTheGradingPlanIsValid() {
            AgentVerifyReport report = report(true, true);
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report);
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testFoo\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";

            StageCheckResult result = check(GenerationStage.TESTS);

            assertThat(result.passed()).isTrue();
            assertThat(result.report()).isSameAs(report);
            assertThat(result.observation()).contains("Grading plan accepted").contains("0 hidden until the due date");
        }

        @Test
        void fails_whenTheDifferentialPassesButTheGradingPlanIsMissing() {
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report(true, true));

            StageCheckResult result = check(GenerationStage.TESTS);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("test-plan.json is missing").contains("testFoo");
        }

        @Test
        void fails_withTheParsersActionableMessage_whenTheGradingPlanIsInvalid() {
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report(true, true));
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testFoo\",\"seam\":\"S1\",\"seamWeightTier\":7,\"visibility\":\"ALWAYS\"}]}";

            StageCheckResult result = check(GenerationStage.TESTS);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("test-plan.json is invalid").contains("tiers must be between 1 and 3");
        }

        @Test
        void rejectedPlanShowsTheVerifiedNamesAndCanBeRepairedWithoutChangingTests() {
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report(true, true));
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"SomeSuite.testFoo\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";

            StageCheckResult rejected = check(GenerationStage.TESTS);

            assertThat(rejected.passed()).isFalse();
            assertThat(rejected.report().solutionPassed()).isTrue();
            assertThat(rejected.observation()).contains("names tests the verifier did not run", "verified behavioral test names: [testFoo]")
                    .doesNotContain("MECHANICAL PRECHECK: PASS");
            sandbox.testPlanJson = sandbox.testPlanJson.replace("SomeSuite.testFoo", "testFoo");
            assertThat(check(GenerationStage.TESTS).passed()).isTrue();
        }

        @Test
        void fails_whenTheGradingPlanNamesATestThatDoesNotExist() {
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report(true, true));
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testGhost\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";

            StageCheckResult result = check(GenerationStage.TESTS);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("names tests the verifier did not run").contains("testGhost").contains("testFoo");
        }

        @Test
        void fails_whenTheSpecDeclaresHiddenVariantsButThePlanHidesNothing() {
            // The spec's own Testing Strategy is the plan's contract: shipping every test visible throws away the overfit resistance it promised.
            exercise = new GenerationInput(exercise.id(), exercise.packageName(), exercise.problemStatement(), true, exercise.baselineGradedTestNames(), Set.of(),
                    GenerationBuildTool.GRADLE);
            sandbox.spec = specWithDesign("| Calculator | computes | stubbed |\n").replace("| S1 | Calculator | typical; zero | 3 | no |",
                    "| S1 | Calculator | typical; zero | 3 | yes |");
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report(true, true));
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testFoo\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";

            StageCheckResult result = check(GenerationStage.TESTS);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("requires AFTER_DUE_DATE variants").contains("S1");
        }

        @Test
        void fails_whenOnlySomeSeamsWithHiddenVariantsHaveHiddenPlanEntries() {
            exercise = new GenerationInput(exercise.id(), exercise.packageName(), exercise.problemStatement(), true, exercise.baselineGradedTestNames(), Set.of(),
                    GenerationBuildTool.GRADLE);
            sandbox.spec = specWithDesign("| Calculator | computes | stubbed |\n").replace("| S1 | Calculator | typical; zero | 3 | no |", """
                    | S1 | Calculator | ordinary values | 3 | yes |
                    | S2 | Calculator | boundary values | 2 | yes |
                    """);
            AgentVerifyReport report = new AgentVerifyReport(2, true, List.of(), 2, true, true, List.of(), List.of("ordinary", "boundary"), List.of(), List.of(), true, List.of());
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report);
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"ordinary\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"AFTER_DUE_DATE\"},"
                    + "{\"name\":\"boundary\",\"seam\":\"S2\",\"seamWeightTier\":2,\"visibility\":\"ALWAYS\"}]}";

            StageCheckResult result = check(GenerationStage.TESTS);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("S2").doesNotContain("S1, S2");
        }

        @Test
        void rejectsUnplannedGradableTests_soNoneBypassTheApprovedPlan() {
            AgentVerifyReport report = new AgentVerifyReport(5, true, List.of(), 5, true, true, List.of(), List.of("testFoo", "testBar"), List.of(), List.of(), true, List.of());
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report);
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testFoo\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";

            StageCheckResult result = check(GenerationStage.TESTS);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("omits verified gradable test", "testBar");
        }

        @Test
        void rejectsWeightDriftAndUnexpectedHiddenTests() {
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report(true, true));
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testFoo\",\"seam\":\"S1\",\"seamWeightTier\":2,\"visibility\":\"ALWAYS\"}]}";
            assertThat(check(GenerationStage.TESTS).observation()).contains("weights do not match", "S1 requires 3");

            exercise = new GenerationInput(exercise.id(), exercise.packageName(), exercise.problemStatement(), true, exercise.baselineGradedTestNames(), Set.of(),
                    GenerationBuildTool.GRADLE);
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report(true, true));
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testFoo\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"AFTER_DUE_DATE\"}]}";
            assertThat(check(GenerationStage.TESTS).observation()).contains("says no hidden variant", "S1");
        }

        @Test
        void rejectsAHiddenOnlySeamBecauseStudentsNeedVisibleEvidence() {
            exercise = new GenerationInput(exercise.id(), exercise.packageName(), exercise.problemStatement(), true, exercise.baselineGradedTestNames(), Set.of(),
                    GenerationBuildTool.GRADLE);
            sandbox.spec = specWithDesign("| Calculator | computes | stubbed |\n").replace("| S1 | Calculator | typical; zero | 3 | no |",
                    "| S1 | Calculator | typical; zero | 3 | yes |");
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report(true, true));
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testFoo\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"AFTER_DUE_DATE\"}]}";

            assertThat(check(GenerationStage.TESTS).observation()).contains("no ALWAYS-visible test", "S1", "formative visible evidence");
        }

        @Test
        void rejectsAfterDueDateVisibilityWhenTheExerciseHasNoDueDate() {
            sandbox.spec = specWithDesign("| Calculator | computes | stubbed |\n").replace("| S1 | Calculator | typical; zero | 3 | no |",
                    "| S1 | Calculator | typical; zero | 3 | yes |");
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report(true, true));
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testFoo\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"AFTER_DUE_DATE\"}]}";

            assertThat(check(GenerationStage.TESTS).observation()).contains("has no due date", "hidden indefinitely");
        }

        @Test
        void reportsTheDifferentialFailureFirst_neverTheMissingPlan_whenBothAreWrong() {
            // A failing differential is the real problem; plan noise on top of it would bury the actionable signal.
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report(false, true));

            StageCheckResult result = check(GenerationStage.TESTS);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("TESTS-stage checks").doesNotContain("test-plan.json");
        }

        @Test
        void rejectsACompleteBuildPairWhenAnotherTestArtifactGateFailsBeforeReadingThePlan() {
            AgentVerifyReport report = new AgentVerifyReport(5, true, List.of(), 5, true, true, List.of(), List.of("testFoo"), List.of(), List.of(), false,
                    List.of("The Java tests do not use @WhitelistPath."));
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report);

            StageCheckResult result = check(GenerationStage.TESTS);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("@WhitelistPath").doesNotContain("test-plan.json is missing");
        }

        @Test
        void fails_whenAPlanEntryHasNoSeamOrNamesASeamTheSpecNeverDeclared() {
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report(true, true));
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testFoo\",\"seamWeightTier\":2,\"visibility\":\"ALWAYS\"}]}";

            assertThat(check(GenerationStage.TESTS).observation()).contains("no seam").contains("S1");

            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testFoo\",\"seam\":\"S2\",\"seamWeightTier\":2,\"visibility\":\"ALWAYS\"}]}";

            assertThat(check(GenerationStage.TESTS).observation()).contains("uses seam(s) the approved Testing Strategy never declared").contains("S2").contains("S1");
        }

        @Test
        void fails_butStillCarriesTheReport_whenTheDifferentialDoesNotHold() {
            AgentVerifyReport report = report(false, true);
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report);

            StageCheckResult result = check(GenerationStage.TESTS);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("do not yet satisfy the TESTS-stage checks");
            assertThat(result.report()).isSameAs(report);
        }

        @Test
        void differentialFailure_explainsHowToTestApprovedStudentCreatedTypesWithoutRestoringThem() {
            sandbox.spec = specWithDesign("| FuelStrategy | designed by students | student-creates |\n");
            approvedSpecs.approve("s", sandbox.spec);
            AgentVerifyReport report = report(true, false);
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenReturn(report);

            StageCheckResult result = check(GenerationStage.TESTS);

            assertThat(result.observation()).contains("approved student-created types are [FuelStrategy]").contains("Do not add their declarations").contains("Class.forName")
                    .contains("dynamic proxy");
        }

        @Test
        void fails_gracefully_whenTheSelfCheckThrows() {
            when(verifier.selfCheckTestsStage(any(), anyString(), eq(exercise), any(), any(SeededStructuralTests.class))).thenThrow(new RuntimeException("build agent lost"));

            StageCheckResult result = check(GenerationStage.TESTS);

            assertThat(result.passed()).isFalse();
            assertThat(result.report()).isNull();
            assertThat(result.observation()).contains("Could not run the differential self-check").contains("build agent lost");
        }
    }

    @Nested
    class Statement {

        @Test
        void fails_whenTheStatementIsMissingOrEmpty() {
            sandbox.problemStatement = "  ";

            StageCheckResult result = check(GenerationStage.STATEMENT);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("problem-statement.md is missing or empty");
        }

        @Test
        void passes_whenNonEmptyAndNoTestsReportIsAvailableYet() {
            StageCheckResult result = check(GenerationStage.STATEMENT, null);

            assertThat(result.passed()).isTrue();
        }

        @Test
        void failsWithTargetedFeedback_whenATaskMarkerIsHiddenInsideMarkdownCode() {
            sandbox.problemStatement = "# Title\n`[task][Sort](testSortsAscending)`\nImplement ascending sorting.\n";

            StageCheckResult result = check(GenerationStage.STATEMENT, null);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("hidden inside Markdown code", "inline backticks", "plain Markdown line").doesNotContain("no Artemis task bindings");
        }

        @Test
        void passes_whenEveryTaskBindingResolvesAgainstTheTestsReportsExactNames() {
            sandbox.problemStatement = "# Title\n[task][Sort](testSortsAscending,testSortsDescending)\nImplement ascending and descending sorting.\n";
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testSortsAscending\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"},"
                    + "{\"name\":\"testSortsDescending\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";
            AgentVerifyReport lastTestsReport = new AgentVerifyReport(2, true, List.of(), 2, true, true, List.of(), List.of("testSortsAscending", "testSortsDescending"), List.of(),
                    List.of(), true, List.of());

            StageCheckResult result = check(GenerationStage.STATEMENT, lastTestsReport);

            assertThat(result.passed()).isTrue();
        }

        @Test
        void fails_whenADiagramTestsColorNameMatchesNoRealTest() {
            // A dead testsColor link renders an element that can never turn green — same resolution standard as a [task] binding.
            sandbox.problemStatement = "# Title\n[task][Sort](testSortsAscending)\n@startuml\nclass A {\n  <color:testsColor(testGhost)>+sort()</color>\n}\n@enduml\n";
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testSortsAscending\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";
            AgentVerifyReport lastTestsReport = new AgentVerifyReport(1, true, List.of(), 1, true, true, List.of(), List.of("testSortsAscending"), List.of(), List.of(), true,
                    List.of());

            StageCheckResult result = check(GenerationStage.STATEMENT, lastTestsReport);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("testsColor").contains("testGhost");
        }

        @Test
        void fails_whenATaskBindsATestTheGradingPlanHidesUntilTheDueDate() {
            // Binding a hidden test renders a checkbox that can never turn green before the deadline AND names the overfit probe in the student's checklist.
            sandbox.problemStatement = "# Title\n[task][Sort](testSortsAscending,testSortsAscending_hidden)\n";
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testSortsAscending\",\"seam\":\"S1\",\"seamWeightTier\":2,\"visibility\":\"ALWAYS\"},"
                    + "{\"name\":\"testSortsAscending_hidden\",\"seam\":\"S1\",\"seamWeightTier\":2,\"visibility\":\"AFTER_DUE_DATE\"}]}";
            AgentVerifyReport lastTestsReport = new AgentVerifyReport(2, true, List.of(), 2, true, true, List.of(), List.of("testSortsAscending", "testSortsAscending_hidden"),
                    List.of(), List.of(), true, List.of());

            StageCheckResult result = check(GenerationStage.STATEMENT, lastTestsReport);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("hides until the due date").contains("testSortsAscending_hidden").contains("must stay unbound");
        }

        @Test
        void fails_whenAHiddenTestNameIsAdvertisedInProseEvenThoughItIsUnbound() {
            sandbox.problemStatement = "# Title\n[task][Sort](testSortsAscending)\nHidden tests: `testSortsAscending_hidden`.\n";
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testSortsAscending\",\"seam\":\"S1\",\"seamWeightTier\":2,\"visibility\":\"ALWAYS\"},"
                    + "{\"name\":\"testSortsAscending_hidden\",\"seam\":\"S1\",\"seamWeightTier\":2,\"visibility\":\"AFTER_DUE_DATE\"}]}";
            AgentVerifyReport lastTestsReport = new AgentVerifyReport(2, true, List.of(), 2, true, true, List.of(), List.of("testSortsAscending", "testSortsAscending_hidden"),
                    List.of(), List.of(), true, List.of());

            StageCheckResult result = check(GenerationStage.STATEMENT, lastTestsReport);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("prose, or appendices").contains("testSortsAscending_hidden");
        }

        @Test
        void passes_whenOnlyVisibleTestsAreBound_andTheHiddenOneIsLeftUnbound() {
            sandbox.problemStatement = "# Title\n[task][Sort](testSortsAscending)\nImplement the sorting strategy.\n";
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testSortsAscending\",\"seam\":\"S1\",\"seamWeightTier\":2,\"visibility\":\"ALWAYS\"},"
                    + "{\"name\":\"testSortsAscending_hidden\",\"seam\":\"S1\",\"seamWeightTier\":2,\"visibility\":\"AFTER_DUE_DATE\"}]}";
            AgentVerifyReport lastTestsReport = new AgentVerifyReport(2, true, List.of(), 2, true, true, List.of(), List.of("testSortsAscending", "testSortsAscending_hidden"),
                    List.of(), List.of(), true, List.of());

            assertThat(check(GenerationStage.STATEMENT, lastTestsReport).passed()).isTrue();
        }

        @Test
        void fails_whenVisibleTestsFromOneSeamAreSplitAcrossTasks() {
            sandbox.problemStatement = "# Title\n[task][Ascending](testSortsAscending)\n[task][Descending](testSortsDescending)\n";
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testSortsAscending\",\"seam\":\"S1\",\"seamWeightTier\":2,\"visibility\":\"ALWAYS\"},"
                    + "{\"name\":\"testSortsDescending\",\"seam\":\"S1\",\"seamWeightTier\":2,\"visibility\":\"ALWAYS\"}]}";
            AgentVerifyReport report = new AgentVerifyReport(2, true, List.of(), 2, true, true, List.of(), List.of("testSortsAscending", "testSortsDescending"), List.of(),
                    List.of(), true, List.of());

            StageCheckResult result = check(GenerationStage.STATEMENT, report);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("one task per student-work seam").contains("S1").contains("split")
                    .contains("exactly [testSortsAscending, testSortsDescending]");
        }

        @Test
        void fails_whenPlantUmlDirectivesLeakOutsideTheDiagramBlock() {
            // 'hide empty fields' after @enduml renders as stray statement text.
            sandbox.problemStatement = "# Title\n@startuml\nclass A\n@enduml\nhide empty fields\n";

            StageCheckResult result = check(GenerationStage.STATEMENT, null);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("OUTSIDE the @startuml");
        }

        @Test
        void fails_whenMultipleTaskLinesShareATitle() {
            // A repeated title is how a 1:1 task-per-test split shows up.
            sandbox.problemStatement = "# T\n[task][Telepathic](testA)\n[task][Telepathic](testB)\n[task][Crane](testC)\n";
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testA\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"},"
                    + "{\"name\":\"testB\",\"seam\":\"S2\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"},"
                    + "{\"name\":\"testC\",\"seam\":\"S3\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";
            AgentVerifyReport lastTestsReport = new AgentVerifyReport(3, true, List.of(), 3, true, true, List.of(), List.of("testA", "testB", "testC"), List.of(), List.of(), true,
                    List.of());

            StageCheckResult result = check(GenerationStage.STATEMENT, lastTestsReport);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("share the same title").contains("Telepathic");
        }

        @Test
        void fails_whenTheStatementWritesAboutStudentsInTheThirdPerson() {
            sandbox.problemStatement = "# T\nStudents must define a strategy interface.\n";

            StageCheckResult result = check(GenerationStage.STATEMENT, null);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("third person");
        }

        @Test
        void fails_whenTheDesignRequiresADiagramButTheStatementHasNone() {
            sandbox.spec = specWithDesign("| Calculator | computes | stubbed |\n| Formatter | formats | student-creates |\n");
            sandbox.problemStatement = "# T\nImplement the strategy.\n";

            StageCheckResult result = check(GenerationStage.STATEMENT, null);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("no @startuml class diagram", "requires one", AgentSystemPrompt.DIAGRAM_REQUIREMENT_RULE);
        }

        @Test
        void ignoresTheAuthorsDiagramAnswerWhenTheDesignNeedsNoDiagram() {
            sandbox.spec = specWithDesign("| Calculator | computes | stubbed |\n").replace("## Diagram\nno — single-class exercise", "## Diagram\nYes – please draw one");
            sandbox.problemStatement = "# T\nExplain the result.\n";

            assertThat(check(GenerationStage.STATEMENT, null).passed()).isTrue();
        }

        @Test
        void fails_whenTaskBindingsHaveNoInstructionsBetweenThem() {
            sandbox.problemStatement = "# Title\n[task][First](testA)\n[task][Second](testB)\n";
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testA\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"},"
                    + "{\"name\":\"testB\",\"seam\":\"S2\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";
            AgentVerifyReport lastTestsReport = new AgentVerifyReport(2, true, List.of(), 2, true, true, List.of(), List.of("testA", "testB"), List.of(), List.of(), true,
                    List.of());

            StageCheckResult result = check(GenerationStage.STATEMENT, lastTestsReport);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("no student-facing instruction", "[task][First]", "[task][Second]");
        }

        @Test
        void retriesTransientDiagramValidationOnTheSameStatement() {
            sandbox.problemStatement = "# Title\n@startuml\nclass A\n@enduml\n";
            when(verifier.hasInvalidDiagramSyntax(sandbox.problemStatement)).thenThrow(new DifferentialVerifier.VerificationInfrastructureException("Unavailable", null))
                    .thenReturn(false);

            assertThat(check(GenerationStage.STATEMENT).passed()).isTrue();
            verify(verifier, times(2)).hasInvalidDiagramSyntax(sandbox.problemStatement);
        }

        @Test
        void passes_whenPlantUmlDirectivesSitInsideTheDiagramBlock() {
            sandbox.problemStatement = "# Title\n@startuml\nclass A\nhide empty fields\nhide empty methods\n@enduml\n";

            StageCheckResult result = check(GenerationStage.STATEMENT, null);

            assertThat(result.passed()).isTrue();
        }

        @Test
        void passes_whenDiagramTestsColorNamesResolve_includingParenthesisedAndStructuralForms() {
            sandbox.problemStatement = "# Title\n[task][Sort](testSortsAscending,testClass[A])\nImplement the sort operation and create its owner type.\n@startuml\nclass A {\n  <color:testsColor(testSortsAscending())>+sort()</color>\n}\n"
                    + "A -up-|> B #testsColor(testClass[A])\n@enduml\n";
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testSortsAscending\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";
            AgentVerifyReport lastTestsReport = new AgentVerifyReport(1, true, List.of(), 1, true, true, List.of(), List.of("testSortsAscending"), List.of(), List.of(), true,
                    List.of());

            StageCheckResult result = check(GenerationStage.STATEMENT, lastTestsReport, Set.of("testClass[A]"));

            assertThat(result.passed()).isTrue();
        }

        @Test
        void failsClosed_whenTheAcceptedTestPlanHandoffCannotBeRead() {
            sandbox.problemStatement = "# Title\n[task][Sort](testSortsAscending)\nImplement ascending sorting.\n";
            AgentVerifyReport lastTestsReport = new AgentVerifyReport(1, true, List.of(), 1, true, true, List.of(), List.of("testSortsAscending"), List.of(), List.of(), true,
                    List.of());

            StageCheckResult missing = check(GenerationStage.STATEMENT, lastTestsReport);

            assertThat(missing.passed()).isFalse();
            assertThat(missing.observation()).contains("accepted test-plan.json handoff", "missing or unreadable", "rather than guessing");

            sandbox.testPlanJson = "{not-json";
            StageCheckResult invalid = check(GenerationStage.STATEMENT, lastTestsReport);

            assertThat(invalid.passed()).isFalse();
            assertThat(invalid.observation()).contains("accepted test-plan.json handoff", "no longer valid", "not valid JSON");
        }

        @Test
        void requiresEveryAuthoritativeStructuralCheckExactlyOnce_evenWhenTheBuildReportOmitsThem() {
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testBehavior\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";
            AgentVerifyReport lastTestsReport = new AgentVerifyReport(1, true, List.of(), 1, true, true, List.of(), List.of("testBehavior"), List.of(), List.of(), true, List.of());
            Set<String> structuralChecks = Set.of("testClass[Strategy]", "testMethods[Strategy]");
            sandbox.problemStatement = "# Title\n[task][Create strategy](testBehavior)\nCreate the strategy and implement its behavior.\n";

            StageCheckResult missing = check(GenerationStage.STATEMENT, lastTestsReport, structuralChecks);

            assertThat(missing.passed()).isFalse();
            assertThat(missing.observation()).contains("must be bound exactly once", "testClass[Strategy]", "testMethods[Strategy]");

            sandbox.problemStatement = "# Title\n[task][Create strategy](testBehavior,testClass[Strategy],testMethods[Strategy])\n"
                    + "Create the strategy and implement its behavior.\n[task][Repeat structure](testClass[Strategy])\nDocument its public type.";
            StageCheckResult duplicate = check(GenerationStage.STATEMENT, lastTestsReport, structuralChecks);

            assertThat(duplicate.passed()).isFalse();
            assertThat(duplicate.observation()).contains("bound more than once", "testClass[Strategy]");
        }

        @Test
        void unresolvedBindingFeedback_doesNotOfferAHiddenTestAsAReplacement() {
            sandbox.problemStatement = "# Title\n[task][Sort](testDoesNotExist)\n";
            sandbox.testPlanJson = "{\"tests\":[{\"name\":\"testSortsAscending\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"},"
                    + "{\"name\":\"testSortsAscending_hidden\",\"seam\":\"S1\",\"seamWeightTier\":2,\"visibility\":\"AFTER_DUE_DATE\"}]}";
            AgentVerifyReport lastTestsReport = new AgentVerifyReport(2, true, List.of(), 2, true, true, List.of(), List.of("testSortsAscending", "testSortsAscending_hidden"),
                    List.of(), List.of(), true, List.of());

            StageCheckResult result = check(GenerationStage.STATEMENT, lastTestsReport);

            assertThat(result.passed()).isFalse();
            // Binding the offered name must not ship a checkbox that cannot turn green.
            assertThat(result.observation()).contains("reference names that match no actual test", "testDoesNotExist", "testSortsAscending")
                    .doesNotContain("testSortsAscending_hidden");
        }
    }

    @Nested
    class ApprovedSpecification {

        @Test
        void derivesTheDiagramRequirementFromTheApprovedDesign_notTheLiveSpec() {
            approvedSpecs.approve("s", specWithDesign("| Calculator | computes | stubbed |\n| Formatter | formats | student-creates |\n"));
            sandbox.spec = specWithDesign("| Calculator | computes | stubbed |\n");
            sandbox.problemStatement = "# T\nImplement it.\n";

            StageCheckResult result = check(GenerationStage.STATEMENT, null);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("no @startuml class diagram", "requires one");
        }
    }

    @Nested
    class HiddenVariantDeclaration {

        @Test
        void readsTheDecisionFromTheTablesLastCell() {
            assertThat(StageChecks.specDeclaresHiddenVariants(specWithDesign("| Calculator | computes | stubbed |\n"))).isFalse();
            assertThat(StageChecks.specDeclaresHiddenVariants(specWithDesign("| Calculator | computes | stubbed |\n").replace("| S1 | Calculator | typical; zero | 3 | no |",
                    "| S1 | Calculator | typical; zero | 3 | yes |"))).isTrue();
        }

        @Test
        void aSectionThatDeclinesHiddenVariantsInProseIsNotReadAsDeclaringThem() {
            // The words "hidden" and "after the due date" appear in the prose while the decision cell says NO; reading the prose would force invented hidden tests.
            String spec = specWithDesign("| Calculator | computes | stubbed |\n").replace("| S1 | Calculator | typical; zero | 3 | no |",
                    "| S1 | Calculator | typical; zero | 3 | no |\n\n                Every test stays visible; no partition gets a hidden after-due-date variant.");

            assertThat(StageChecks.specDeclaresHiddenVariants(spec)).isFalse();
        }

        @Test
        void aStructuralYesInAnotherColumnDoesNotCountAsAHiddenDeclaration() {
            // A "yes" anywhere else in the section must not satisfy the hidden-variant declaration.
            String spec = specWithDesign("| Calculator | computes | stubbed |\n")
                    .replace("| Seam | Owner type | Observable responsibility | Weight | Hidden variant |", "| Seam | Owner type | Structural | Weight | Hidden variant |")
                    .replace("| S1 | Calculator | typical; zero | 3 | no |", "| S1 | Calculator | yes | 3 | no |");

            assertThat(StageChecks.specDeclaresHiddenVariants(spec)).isFalse();
        }
    }

    @Nested
    class SpecDrift {

        @Test
        void laterStageFails_whenSpecMdWasEditedIntoAnInvalidSpecification() {
            // A later stage appending [task] bindings to SPEC.md silently disarms the statement's diagram-coherence check, so the drift is caught where it happens.
            sandbox.spec = sandbox.spec + "\n## Tasks\n[task][Do it](testDoIt)\n";

            StageCheckResult result = check(GenerationStage.STATEMENT);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("SPEC.md is no longer a valid specification").contains("must not contain [task] bindings")
                    .contains("belong in problem-statement.md");
        }

        @Test
        void laterStageRunsItsOwnCheck_whenThereIsNoSpecAtAll() {
            // The SPEC stage does not run when the instructor's own problem statement IS the specification, so a missing SPEC.md must never block a later stage.
            sandbox.spec = null;

            assertThat(check(GenerationStage.STATEMENT).passed()).isTrue();
        }
    }

    @Nested
    class Spec {

        private static final String VALID_SPEC = """
                # Exercise

                ## Rules
                - R1: computes a result from the input.

                ## Worked Examples
                | Rules | Input | Expected |
                |-------|-------|----------|
                | R1 | 2 | 4 |
                | R1 | 3 | 9 |

                ## Design
                | Type | Role | Template status |
                |------|------|-----------------|
                | Calculator | computes the result | stubbed |

                ## Public API
                ### Calculator
                ```java
                public class Calculator {
                    public int calculate(int input);
                }
                ```

                ## Testing Strategy
                | Seam | Owner type | Observable responsibility | Weight | Hidden variant |
                |------|------------|------------|--------|----------------|
                | S1 | Calculator | typical and zero | 3 | yes |

                ## Contract Risk Inventory
                | Seam | Rules | Admitted partitions | Excluded inputs |
                |------|-------|---------------------|-----------------|
                | S1 | R1 | S1.P1: typical, zero, negative, and int extrema | none |

                ## Diagram
                no — single-class exercise
                """;

        @Test
        void memberCreationIsApprovedOnlyForAStudentOwnedExistingClass() {
            sandbox.spec = VALID_SPEC.replace("| 3 | yes |", "| 3 | no |").replace("public int calculate(int input);", "/** @studentCreates */ public int calculate(int input);");
            assertThat(check(GenerationStage.SPEC).passed()).isTrue();

            sandbox.spec = sandbox.spec.replace("| computes the result | stubbed |", "| computes the result | given |");
            assertThat(check(GenerationStage.SPEC).observation()).contains("Given types cannot contain @studentCreates members");
        }

        @Test
        void namesTheReflectionConsequenceOfStudentCreatedOwnershipWhenTheContractIsFrozen() {
            // Learning this only from downstream "cannot find symbol" errors cycles the repair budget between re-adding the type and the ownership gate rejecting it.
            exercise = new GenerationInput(exercise.id(), exercise.packageName(), exercise.problemStatement(), true, exercise.baselineGradedTestNames(), Set.of(),
                    GenerationBuildTool.GRADLE);
            sandbox.spec = specWithDesign("| Stack | student work | student-creates |\n| OverflowPolicy | supplied policy | given |\n");

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).isTrue();
            assertThat(result.observation()).contains("compile against the template too").contains("Stack").contains("Class.forName").contains("ownership gate will always reject");
        }

        /** A specification whose Testing Strategy carries exactly the seam rows given, with a rules table of the requested size. */
        private static String specWithRulesAndSeams(int rules, int seams) {
            StringBuilder ruleRows = new StringBuilder();
            for (int rule = 1; rule <= rules; rule++) {
                ruleRows.append("| R").append(rule).append(" | the calculator handles case ").append(rule).append(". |\n");
            }
            StringBuilder seamRows = new StringBuilder();
            StringBuilder riskRows = new StringBuilder();
            for (int seam = 1; seam <= seams; seam++) {
                seamRows.append("| S").append(seam).append(" | Calculator | behaviour ").append(seam).append(" | 3 | no |\n");
                riskRows.append("| S").append(seam).append(" | R").append(Math.min(seam, rules)).append(" | S").append(seam)
                        .append(".P1: typical, zero, and int extrema | none |\n");
            }
            return """
                    # Exercise

                    ## Rules
                    | ID | Rule |
                    |----|------|
                    """ + ruleRows + """

                    ## Worked Examples
                    | Rules | Input | Expected |
                    |-------|-------|----------|
                    | R1 | 2 | 4 |
                    | R1 | 3 | 9 |

                    ## Design
                    | Type | Role | Template status |
                    |------|------|-----------------|
                    | Calculator | computes | stubbed |

                    ## Public API
                    ### Calculator
                    ```java
                    public class Calculator {
                        public int calculate(int input);
                    }
                    ```

                    ## Testing Strategy
                    | Seam | Owner type | Observable responsibility | Weight | Hidden variant |
                    |------|------------|------------|--------|----------------|
                    """ + seamRows + """

                    ## Contract Risk Inventory
                    | Seam | Rules | Admitted partitions | Excluded inputs |
                    |------|-------|---------------------|-----------------|
                    """ + riskRows + """

                    ## Diagram
                    no — single-class exercise
                    """;
        }

        /** A gate-valid specification whose Rules section is exactly the rows given. */
        private static String specWithRules(String ruleRows) {
            return """
                    # Exercise

                    ## Rules
                    | ID | Rule |
                    |----|------|
                    """ + ruleRows + """

                    ## Worked Examples
                    | Rules | Input | Expected |
                    |-------|-------|----------|
                    | R1 | 2 | 4 |
                    | R1 | 3 | 9 |

                    ## Design
                    | Type | Role | Template status |
                    |------|------|-----------------|
                    | Calculator | computes | stubbed |

                    ## Public API
                    ### Calculator
                    ```java
                    public class Calculator {
                        public int calculate(int input);
                    }
                    ```

                    ## Testing Strategy
                    | Seam | Owner type | Observable responsibility | Weight | Hidden variant |
                    |------|------------|------------|--------|----------------|
                    | S1 | Calculator | typical and zero | 3 | no |

                    ## Contract Risk Inventory
                    | Seam | Rules | Admitted partitions | Excluded inputs |
                    |------|-------|---------------------|-----------------|
                    | S1 | R1 | S1.P1: typical, zero, and int extrema | none |

                    ## Diagram
                    no — single-class exercise
                    """;
        }

        @Test
        void acceptsOneStudentWorkSeamWithSeveralBehavioralPartitions() {
            // Seam cardinality describes independently actionable student work, not the number of behavioral partitions: four rules on one method are still one seam.
            sandbox.spec = specWithRulesAndSeams(4, 1);

            assertThat(check(GenerationStage.SPEC).passed()).isTrue();
        }

        @Test
        void advisesOnATechniqueMandateWithoutRejectingTheSpecification() {
            // A false rejection here discards a sound contract with no recourse; as advice on a pass it still reaches the agent while the specification is editable.
            sandbox.spec = specWithRules("| R1 | `sum` must be implemented recursively. |\n| R2 | `sum` returns 0 for an empty list. |\n");

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).as("advice, not a gate").isTrue();
            assertThat(result.observation()).contains("state an implementation technique").contains("do NOT give it a Testing Strategy seam").contains("call counters")
                    .contains("passes").contains("Reading the student's source file is rejected outright");
        }

        @Test
        void saysNothingAboutTechniqueWhenNoRuleMandatesOne() {
            sandbox.spec = specWithRulesAndSeams(3, 1);

            assertThat(check(GenerationStage.SPEC).observation()).doesNotContain("state an implementation technique");
        }

        @Test
        void acceptsManyRulesOnceTheyAreSplitAcrossSeams() {
            sandbox.spec = specWithRulesAndSeams(7, 3);

            assertThat(check(GenerationStage.SPEC).passed()).isTrue();
        }

        @Test
        void omitsTheReflectionConsequenceWhenNoTypeIsStudentCreated() {
            exercise = new GenerationInput(exercise.id(), exercise.packageName(), exercise.problemStatement(), true, exercise.baselineGradedTestNames(), Set.of(),
                    GenerationBuildTool.GRADLE);
            sandbox.spec = specWithDesign("| Calculator | computes | stubbed |\n");

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).isTrue();
            assertThat(result.observation()).doesNotContain("Class.forName");
        }

        @Test
        void acceptsEveryDesignRowAsStudentCreated_whenTheBriefRequiresDesigningEveryClass() {
            exercise = new GenerationInput(exercise.id(), exercise.packageName(), exercise.problemStatement(), true, exercise.baselineGradedTestNames(), Set.of(),
                    GenerationBuildTool.GRADLE);
            sandbox.spec = specWithDesign("| BaseShape | abstract base | student-creates |\n| Rectangle | concrete shape | student-creates |\n");

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).isTrue();
        }

        @Test
        void passes_withRulesAndABranchingWorkedExamplesTable_andEchoesTheParsedTemplatePlan() {
            exercise = new GenerationInput(exercise.id(), exercise.packageName(), exercise.problemStatement(), true, exercise.baselineGradedTestNames(), Set.of(),
                    GenerationBuildTool.GRADLE);
            sandbox.spec = VALID_SPEC;

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).isTrue();
            assertThat(result.observation()).contains("Calculator=stubbed");
        }

        @Test
        void readsTheWeightFromItsNamedColumnWhenTheTableCarriesAdditionalTraceability() {
            exercise = new GenerationInput(exercise.id(), exercise.packageName(), exercise.problemStatement(), true, exercise.baselineGradedTestNames(), Set.of(),
                    GenerationBuildTool.GRADLE);
            sandbox.spec = VALID_SPEC
                    .replace("| Seam | Owner type | Observable responsibility | Weight | Hidden variant |",
                            "| Seam | Owner type | Observable responsibility | Rules | Weight | Hidden variant |")
                    .replace("| S1 | Calculator | typical and zero | 3 | yes |", "| S1 | Calculator | typical and zero | R1 | 3 | yes |");

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).isTrue();
        }

        @Test
        void acceptsMarkdownEmphasisAroundAnOtherwiseExactTemplateStatusToken() {
            exercise = new GenerationInput(exercise.id(), exercise.packageName(), exercise.problemStatement(), true, exercise.baselineGradedTestNames(), Set.of(),
                    GenerationBuildTool.GRADLE);
            sandbox.spec = specWithDesign("| Calculator | computes the result | **student‑creates** |\n| Support | supplied helper | given |\n");

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).isTrue();
            assertThat(result.observation()).contains("Calculator=student-creates");
            assertThat(StageChecks.specStudentCreatedTypes(sandbox.spec)).containsExactly("Calculator");
        }

        @Test
        void fails_whenTheDesignSectionHasNoDataRows() {
            sandbox.spec = VALID_SPEC.replace("| Calculator | computes the result | stubbed |\n", "");

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("'## Design' section has no data rows");
        }

        @Test
        void rejectsAGivenJavaTypeWhosePublicApiDependsOnATypeAbsentFromTheTemplate() {
            exercise = new GenerationInput(exercise.id(), exercise.packageName(), exercise.problemStatement(), true, exercise.baselineGradedTestNames(), Set.of(),
                    GenerationBuildTool.GRADLE);
            sandbox.spec = VALID_SPEC.replace("| Calculator | computes the result | stubbed |", """
                    | Calculator | given context | given |
                    | Policy | interchangeable policy | student-creates |\
                    """).replace(publicApiFor("Calculator").strip(), """
                    ### `Calculator`
                    ```java
                    public class Calculator {
                        public Calculator(Policy policy);
                        public int calculate(int input);
                    }
                    ```

                    ### `Policy`
                    ```java
                    public interface Policy {
                        int calculate(int input);
                    }
                    ```\
                    """).replace("| S1 | Calculator | typical and zero | 3 | yes |", "| S1 | Policy | typical and zero | 3 | yes |");

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("given or stubbed Java types", "Calculator->Policy", "compiling template", "coherent ownership graph");
        }

        @Test
        void rejectsAStubbedJavaTypeWhosePublicApiDependsOnATypeAbsentFromTheTemplate() {
            exercise = new GenerationInput(exercise.id(), exercise.packageName(), exercise.problemStatement(), true, exercise.baselineGradedTestNames(), Set.of(),
                    GenerationBuildTool.GRADLE);
            sandbox.spec = VALID_SPEC.replace("| Calculator | computes the result | stubbed |", """
                    | Calculator | stubbed context | stubbed |
                    | Policy | interchangeable policy | student-creates |\
                    """).replace(publicApiFor("Calculator").strip(), """
                    ### `Calculator`
                    ```java
                    public class Calculator {
                        public Calculator(Policy policy);
                        public int calculate(int input);
                    }
                    ```

                    ### `Policy`
                    ```java
                    public interface Policy {
                        int calculate(int input);
                    }
                    ```\
                    """).replace("| S1 | Calculator | typical and zero | 3 | yes |", "| S1 | Policy | typical and zero | 3 | yes |");

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("given or stubbed Java types", "Calculator->Policy", "compiling template", "coherent ownership graph");
        }

        @Test
        void fails_whenADesignRowCarriesNoValidTemplateStatusToken() {
            // Only the literal status tokens are enforceable; a verbose variant such as "student-implements-stubbed" is not one of them.
            sandbox.spec = VALID_SPEC.replace("| Calculator | computes the result | stubbed |", "| Calculator | computes the result | student-implements-stubbed |");

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("no valid final Template status cell", "Calculator", "LAST cell", "Do not move the token into the Role cell");
        }

        @Test
        void fails_whenAStatusTokenAppearsBeforeAnInvalidFinalStatusCell() {
            sandbox.spec = VALID_SPEC.replace("| Calculator | computes the result | stubbed |", "| Calculator | student-creates | absent |");

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("no valid final Template status cell", "Calculator", "LAST cell");
        }

        @Test
        void fails_whenTestingStrategySeamsAreMissingMalformedOrDuplicated() {
            sandbox.spec = VALID_SPEC.replace("| S1 | Calculator | typical and zero | 3 | yes |", "| compute | Calculator | typical and zero | 3 | no |");

            assertThat(check(GenerationStage.SPEC).observation()).contains("stable seam ID").contains("S1, S2");

            sandbox.spec = VALID_SPEC.replace("| S1 | Calculator | typical and zero | 3 | yes |", "| S1 | Calculator | typical | 3 | no |\n| S1 | Calculator | zero | 2 | no |");

            assertThat(check(GenerationStage.SPEC).observation()).contains("duplicate").contains("S1");
        }

        @Test
        void fails_whenASeamOwnerIsMissingUnknownOrGiven() {
            sandbox.spec = VALID_SPEC.replace("| S1 | Calculator | typical and zero | 3 | yes |", "| S1 | typical and zero | 3 | yes |");
            assertThat(check(GenerationStage.SPEC).observation()).contains("Owner type", "S1");

            sandbox.spec = VALID_SPEC.replace("| S1 | Calculator | typical and zero | 3 | yes |", "| S1 | MissingType | typical and zero | 3 | yes |");
            assertThat(check(GenerationStage.SPEC).observation()).contains("do not name a type", "S1->MissingType");

            sandbox.spec = VALID_SPEC.replace("| Calculator | computes the result | stubbed |", "| Calculator | computes the result | given |");
            assertThat(check(GenerationStage.SPEC).observation()).contains("marked given", "S1->Calculator");
        }

        @Test
        void preservesJavaIdentifierUnderscoresAndAcceptsAnOptionalTrailingTablePipe() {
            exercise = new GenerationInput(exercise.id(), exercise.packageName(), exercise.problemStatement(), true, exercise.baselineGradedTestNames(), Set.of(),
                    GenerationBuildTool.GRADLE);
            sandbox.spec = VALID_SPEC.replace("Calculator", "Damage_Strategy").replace("| S1 | Damage_Strategy | typical and zero | 3 | yes |",
                    "| S1 | Damage_Strategy | typical and zero | 3 | yes");

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).isTrue();
            assertThat(result.observation()).contains("S1->Damage_Strategy(stubbed)");
            assertThat(StageChecks.hiddenVariantSeamIds(sandbox.spec)).containsExactly("S1");
        }

        @Test
        void rejectsHiddenVariantsWhenTheExerciseHasNoDueDate() {
            sandbox.spec = VALID_SPEC;

            assertThat(check(GenerationStage.SPEC).observation()).contains("has no due date", "hidden indefinitely");
        }

        @Test
        void rejectsAMisnamedOwnerHeaderAndDuplicateDesignType() {
            sandbox.spec = VALID_SPEC.replace("| Seam | Owner type |", "| Seam | Partitions | ");
            assertThat(check(GenerationStage.SPEC).observation()).contains("second Testing Strategy column", "Owner type");

            sandbox.spec = VALID_SPEC.replace("| Calculator | computes the result | stubbed |",
                    "| Calculator | computes the result | stubbed |\n| Calculator | contradicts ownership | student-creates |");
            assertThat(check(GenerationStage.SPEC).observation()).contains("same type more than once", "Calculator");
        }

        @Test
        void rejectsAMisnamedOrEmptyObservableResponsibility() {
            sandbox.spec = VALID_SPEC.replace("| Seam | Owner type | Observable responsibility |", "| Seam | Owner type | Partitions |");
            assertThat(check(GenerationStage.SPEC).observation()).contains("third Testing Strategy column", "Observable responsibility");

            sandbox.spec = VALID_SPEC.replace("| S1 | Calculator | typical and zero | 3 | yes |", "| S1 | Calculator |  | 3 | yes |");
            assertThat(check(GenerationStage.SPEC).observation()).contains("do not state an Observable responsibility", "S1");

            sandbox.spec = VALID_SPEC.replace("| S1 | Calculator | typical and zero | 3 | yes |", "| S1 | Calculator | typical and zero | core | yes |");
            assertThat(check(GenerationStage.SPEC).observation()).contains("weight tier", "1, 2, or 3", "S1");
        }

        @Test
        void rejectsAMisnamedWeightHeaderWithAnActionableHeaderDiagnostic() {
            sandbox.spec = VALID_SPEC.replace("| Weight | Hidden variant |", "| Tier | Hidden variant |");

            assertThat(check(GenerationStage.SPEC).observation()).contains("column named exactly 'Weight'", "Tier");
        }

        @Test
        void fails_whenTheSpecIsMissing() {
            sandbox.spec = null;

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("SPEC.md is missing or empty");
        }

        @Test
        void fails_whenRequiredSectionsAreMissing() {
            sandbox.spec = "# Exercise\n\nSome prose without the required sections.";

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("missing required section(s)").contains("## Rules").contains("## Worked Examples").contains("## Design")
                    .contains("## Public API").contains("## Testing Strategy").contains("## Contract Risk Inventory").doesNotContain("## Diagram");
        }

        @Test
        void acceptsInlineCodeFormattingAroundStableRiskPartitions() {
            exercise = new GenerationInput(exercise.id(), exercise.packageName(), exercise.problemStatement(), true, exercise.baselineGradedTestNames(), Set.of(),
                    GenerationBuildTool.GRADLE);
            for (String partitions : List.of("S1.P1: typical; S1.P2: extrema", "`S1.P1: typical`; `S1.P2: extrema`", "`S1.P1`: typical; `S1.P2`: extrema",
                    "`S1.P1: typical; S1.P2: extrema`", "S1.P1: empty (passes in both modes; fault returns zero); S1.P2: nonempty (nested (case; detail))")) {
                sandbox.spec = VALID_SPEC.replace("S1.P1: typical, zero, negative, and int extrema", partitions);
                assertThat(check(GenerationStage.SPEC).passed()).as(partitions).isTrue();
                assertThat(StageChecks.riskPartitionIds(sandbox.spec)).containsExactly("S1.P1", "S1.P2");
            }
        }

        @Test
        void formattedRiskPartitionsStillRequireDescriptionsCorrectOwnershipAndUniqueIds() {
            exercise = new GenerationInput(exercise.id(), exercise.packageName(), exercise.problemStatement(), true, exercise.baselineGradedTestNames(), Set.of(),
                    GenerationBuildTool.GRADLE);
            for (String partitions : List.of("`S1.P1:`", "`S2.P1: typical`", "`S1.P0: typical`", "`S1.P1: typical`; `S1.P1: duplicate`", "S1.P1: typical; unlabeled",
                    "S1.P1: typical (unclosed; S1.P2: extrema", "S1.P1: typical); S1.P2: extrema")) {
                sandbox.spec = VALID_SPEC.replace("S1.P1: typical, zero, negative, and int extrema", partitions);
                assertThat(check(GenerationStage.SPEC).passed()).as(partitions).isFalse();
            }
        }

        @Test
        void rejectsAnIncompleteOrUnauthorizedContractRiskInventory() {
            exercise = new GenerationInput(exercise.id(), exercise.packageName(), exercise.problemStatement(), true, exercise.baselineGradedTestNames(), Set.of(),
                    GenerationBuildTool.GRADLE);
            sandbox.spec = VALID_SPEC.replace("| S1 | R1 | S1.P1: typical, zero, negative, and int extrema | none |", "| S2 | R1 | S2.P1: typical | none |");
            assertThat(check(GenerationStage.SPEC).observation()).contains("cover every Testing Strategy seam exactly once").contains("Missing seams: [S1]")
                    .contains("unknown seams: [S2]");

            sandbox.spec = VALID_SPEC.replace("| S1 | R1 | S1.P1: typical, zero, negative, and int extrema | none |", "| S1 | R9 | S1.P1: typical | none |");
            assertThat(check(GenerationStage.SPEC).observation()).contains("do not cite a declared rule", "S1");

            sandbox.spec = VALID_SPEC.replace("| S1 | R1 | S1.P1: typical, zero, negative, and int extrema | none |", "| S1 | R1 |  | none |");
            assertThat(check(GenerationStage.SPEC).observation()).contains("stable admitted-partition IDs", "S1");
        }

        @Test
        void rejectsUnstableCrossSeamOrDuplicateRiskPartitionIds() {
            exercise = new GenerationInput(exercise.id(), exercise.packageName(), exercise.problemStatement(), true, exercise.baselineGradedTestNames(), Set.of(),
                    GenerationBuildTool.GRADLE);
            sandbox.spec = VALID_SPEC.replace("S1.P1: typical, zero, negative, and int extrema", "typical; zero");
            assertThat(check(GenerationStage.SPEC).observation()).contains("stable admitted-partition IDs", "S1.P1");

            sandbox.spec = VALID_SPEC.replace("S1.P1: typical, zero, negative, and int extrema", "S2.P1: typical");
            assertThat(check(GenerationStage.SPEC).observation()).contains("stable admitted-partition IDs", "S1");

            sandbox.spec = VALID_SPEC.replace("S1.P1: typical, zero, negative, and int extrema", "S1.P1: typical; S1.P1: extrema");
            assertThat(check(GenerationStage.SPEC).observation()).contains("reuses partition IDs", "S1.P1");
        }

        @Test
        void fails_whenTaskBindingsOrDiagramsAppearAtSpecTime() {
            sandbox.spec = VALID_SPEC + "\n[task][Do it](testDoIt)\n";

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("must not contain [task] bindings or PlantUML diagrams");
        }

        @Test
        void fails_whenTheWorkedExamplesTableHasFewerThanTwoDataRows() {
            sandbox.spec = VALID_SPEC.replace("| R1 | 3 | 9 |\n", "");

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("at least two data rows");
        }

        @Test
        void rejectsAHeadingThatOnlyStartsWithTheRequiredHeading() {
            sandbox.spec = VALID_SPEC.replace("## Design", "## Design notes");

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).isFalse();
            assertThat(result.observation()).contains("missing required section", "## Design");
        }

        @Test
        void doesNotInferExampleQualityFromTheLastTableCellAlone() {
            exercise = new GenerationInput(exercise.id(), exercise.packageName(), exercise.problemStatement(), true, exercise.baselineGradedTestNames(), Set.of(),
                    GenerationBuildTool.GRADLE);
            sandbox.spec = VALID_SPEC.replace("""
                    | Rules | Input | Expected |
                    |-------|-------|----------|
                    | R1 | 2 | 4 |
                    | R1 | 3 | 9 |\
                    """, """
                    | Rules | Input | Expected order | Remaining capacity |
                    |-------|-------|----------------|--------------------|
                    | R1 | A, B | A, B | 4 |
                    | R1 | A, B | B, A | 4 |\
                    """);

            StageCheckResult result = check(GenerationStage.SPEC);

            assertThat(result.passed()).isTrue();
        }
    }

}
