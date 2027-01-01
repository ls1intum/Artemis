package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.hyperion.protocol.SpecFidelityReport;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic.BriefLearningGoals;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic.BriefLearningGoals.ConstructorBaseline;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic.BriefLearningGoals.DeclarationScope;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic.BriefLearningGoals.SuppliedDeclaration;

class BriefScaffoldingGateTest {

    private static final String BRIEF = "Add a constructor to the existing class that had none.";

    private static final BriefLearningGoals GOALS = new BriefLearningGoals(BRIEF, List.of(new BriefLearningGoals.Goal("G1", BRIEF, ConstructorBaseline.NO_EXPLICIT_CONSTRUCTORS)));

    private static String specification(String constructors) {
        return """
                ## Design
                | Type | Template status |
                | --- | --- |
                | Meter | stubbed |
                ## Public API
                ```java
                public class Meter {
                %s
                    public int reading();
                }
                ```
                """.formatted(constructors);
    }

    @Test
    void afterRepairTheClassBodyTodoAloneCannotSatisfyTheSuppliedSignature() {
        String brief = "Supply ParcelPostage.postageCents. Students implement the body.";
        var goals = new BriefLearningGoals(brief, List.of(new BriefLearningGoals.Goal("G1", "Students implement the body.")),
                List.of(new SuppliedDeclaration("Supply ParcelPostage.postageCents.", DeclarationScope.MEMBER, "ParcelPostage", "postageCents")));
        String spec = specification("").replace("Meter", "ParcelPostage").replace("public int reading()", "public static int postageCents(int grams)");
        String path = "src/ParcelPostage.java";
        String source = "public class ParcelPostage { public static int postageCents(int grams) { return grams; } }";
        Map<String, String> solution = Map.of(path, source);
        Map<String, String> missing = Map.of(path, "public class ParcelPostage { // TODO: Add method postageCents(int grams)\n}");
        Map<String, String> supplied = Map.of(path, source.replace("return grams;", "// TODO: Calculate the postage\nthrow new UnsupportedOperationException();"));

        assertThat(BriefScaffoldingGate.checkSpecification(goals, spec).findings()).isEmpty();
        assertThat(ApprovedOwnershipGate.approvedSpecificationReasons(spec, missing, solution)).singleElement().asString().contains("missing", "postageCents");
        assertThat(ApprovedOwnershipGate.approvedSpecificationReasons(spec, supplied, solution)).isEmpty();
    }

    @Test
    void aSuppliedTypeStillAllowsLearnersToDeclareItsNewMembers() {
        String brief = "Supply Meter. Students declare reading and a constructor.";
        var goals = new BriefLearningGoals(brief, List.of(new BriefLearningGoals.Goal("G1", "Students declare reading and a constructor.")),
                List.of(new SuppliedDeclaration("Supply Meter.", DeclarationScope.TYPE, "Meter", null)));
        String spec = specification("/** @studentCreates */ public Meter(int initial);").replace("public int reading();", "/** @studentCreates */ public int reading();");

        assertThat(BriefScaffoldingGate.checkSpecification(goals, spec).findings()).isEmpty();
        assertThat(BriefScaffoldingGate.checkSpecification(goals, spec.replace("stubbed", "student-creates")).findings()).singleElement().asString().contains("Meter");
    }

    @Test
    void aSuppliedMethodDoesNotRequireEveryDeclarationInItsType() {
        String brief = "Supply Meter.reading. Students implement its body and add a constructor.";
        var goals = new BriefLearningGoals(brief, List.of(new BriefLearningGoals.Goal("G1", "Students implement its body and add a constructor.")),
                List.of(new SuppliedDeclaration("Supply Meter.reading.", DeclarationScope.MEMBER, "Meter", "reading")));
        String spec = specification("/** @studentCreates */ public Meter(int initial);");

        assertThat(BriefScaffoldingGate.checkSpecification(goals, spec).findings()).isEmpty();
        assertThat(BriefScaffoldingGate.checkSpecification(goals, spec.replace("reading", "other")).findings()).singleElement().asString().contains("Meter.reading");
        String missing = spec.replace("public int reading();", "/** @studentCreates */ public int reading();");
        assertThat(BriefScaffoldingGate.artifactFindings(goals, missing, Map.of(), Map.of())).singleElement().extracting(SpecFidelityReport.Finding::kind)
                .isEqualTo(SpecFidelityReport.Kind.SPECIFICATION_REVIEW_FINDING);
    }

    @Test
    void aSuppliedApiCanLeaveThePrivateRepresentationAndImplementationToLearners() {
        String brief = "Supply the public API, leave implementation and private data structures to students.";
        var goals = new BriefLearningGoals(brief, List.of(new BriefLearningGoals.Goal("G1", "leave implementation and private data structures to students.")),
                List.of(new SuppliedDeclaration("Supply the public API", DeclarationScope.PUBLIC_API, null, null)));
        String spec = specification("public Meter();").replace("Meter", "RoomBooking").replace("reading()", "freeMinutes(String room)");

        assertThat(BriefScaffoldingGate.checkSpecification(goals, spec).findings()).isEmpty();
        assertThat(BriefScaffoldingGate.checkSpecification(goals, spec.replace("stubbed", "student-creates")).findings()).singleElement().asString().contains("RoomBooking");
        assertThat(BriefScaffoldingGate.checkSpecification(goals, spec.replace("public int", "/** @studentCreates */ public int")).findings()).singleElement().asString()
                .contains("RoomBooking", "@studentCreates");
        assertThat(BriefScaffoldingGate.checkSpecification(goals, spec.replace("public RoomBooking();", "/** @studentCreates */ public RoomBooking();")).findings()).singleElement()
                .asString().contains("RoomBooking", "@studentCreates");
    }

    @Test
    void theExplicitlySuppliedOverloadMustBeTheOnePresentInTheStarter() {
        String brief = "Supply Meter(int initial). Students create Meter().";
        var goals = new BriefLearningGoals(brief, List.of(new BriefLearningGoals.Goal("G1", "Students create Meter().")),
                List.of(new SuppliedDeclaration("Supply Meter(int initial).", DeclarationScope.MEMBER, "Meter", "Meter")));
        String supplied = "public Meter(int start); /** @studentCreates */ public Meter();";
        String reversed = "/** @studentCreates */ public Meter(int start); public Meter();";
        assertThat(BriefScaffoldingGate.checkSpecification(goals, specification(supplied)).findings()).isEmpty();
        assertThat(BriefScaffoldingGate.checkSpecification(goals, specification(reversed)).findings()).singleElement().asString().contains("Meter(int initial)");
    }

    @Test
    void suppliedVarargsCannotBeReplacedByOneScalarParameter() {
        String brief = "Supply reading(int... values).";
        var goals = new BriefLearningGoals(brief, List.of(new BriefLearningGoals.Goal("G1", brief)),
                List.of(new SuppliedDeclaration(brief, DeclarationScope.MEMBER, "Meter", "reading")));
        String supplied = specification("").replace("reading()", "reading(int... values)");
        assertThat(BriefScaffoldingGate.checkSpecification(goals, supplied).findings()).isEmpty();
        assertThat(BriefScaffoldingGate.checkSpecification(goals, supplied.replace("int...", "int")).findings()).hasSize(1);
    }

    @Test
    void suppliedOverloadsUseTheSameJavaTypeIdentityAsTheStructuralContract() {
        String brief = "Supply reading(String).";
        var goals = new BriefLearningGoals(brief, List.of(new BriefLearningGoals.Goal("G1", brief)),
                List.of(new SuppliedDeclaration(brief, DeclarationScope.MEMBER, "Meter", "reading")));
        String qualified = specification("").replace("reading()", "reading(java.lang.String label)");
        assertThat(BriefScaffoldingGate.checkSpecification(goals, qualified).findings()).isEmpty();
        assertThat(BriefScaffoldingGate.checkSpecification(goals, qualified.replace("java.lang.String", "java.lang.Integer")).findings()).hasSize(1);

        String reverse = "Supply reading(java.util.Map<String, java.lang.Integer> counts).";
        var qualifiedBrief = new BriefLearningGoals(reverse, List.of(new BriefLearningGoals.Goal("G1", reverse)),
                List.of(new SuppliedDeclaration(reverse, DeclarationScope.MEMBER, "Meter", "reading")));
        String simple = specification("").replace("reading()", "reading(Map<String,Integer> values)");
        assertThat(BriefScaffoldingGate.checkSpecification(qualifiedBrief, simple).findings()).isEmpty();
    }

    @Test
    void suppliedSignatureDistinguishesParameterSeparatorsFromGenericArguments() {
        String brief = "Supply reading(Map<String, Integer> counts, final int limit).";
        var goals = new BriefLearningGoals(brief, List.of(new BriefLearningGoals.Goal("G1", brief)),
                List.of(new SuppliedDeclaration(brief, DeclarationScope.MEMBER, "Meter", "reading")));
        String supplied = specification("").replace("reading()", "reading(Map<String, Integer> values, int max)");
        assertThat(BriefScaffoldingGate.checkSpecification(goals, supplied).findings()).isEmpty();
        assertThat(BriefScaffoldingGate.checkSpecification(goals, supplied.replace(", int max", "")).findings()).hasSize(1);
        assertThat(BriefScaffoldingGate.checkSpecification(goals, supplied.replace("int max", "long max")).findings()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = { "the method that returns the current value", "current value", "Current value", "Returns the current value" })
    void explanatoryParenthesesStillRequireTheNamedMember(String explanation) {
        String brief = "Supply Meter.reading (" + explanation + ").";
        var goals = new BriefLearningGoals(brief, List.of(new BriefLearningGoals.Goal("G1", brief)),
                List.of(new SuppliedDeclaration(brief, DeclarationScope.MEMBER, "Meter", "reading")));
        assertThat(BriefScaffoldingGate.checkSpecification(goals, specification("")).findings()).isEmpty();
        String missing = specification("").replace("public int reading();", "/** @studentCreates */ public int reading();");
        assertThat(BriefScaffoldingGate.checkSpecification(goals, missing).findings()).hasSize(1);
    }

    @Test
    void spacingCannotHideAnOverloadThatIsMissingOrAssignedToStudents() {
        String brief = "Supply Meter.reading (String label).";
        var goals = new BriefLearningGoals(brief, List.of(new BriefLearningGoals.Goal("G1", brief)),
                List.of(new SuppliedDeclaration(brief, DeclarationScope.MEMBER, "Meter", "reading")));
        assertThat(BriefScaffoldingGate.checkSpecification(goals, specification("")).findings()).hasSize(1);
        String spec = specification("/** @studentCreates */ public int reading(String name);");
        assertThat(BriefScaffoldingGate.checkSpecification(goals, spec).findings()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = { "reading(LocalDate day)", "reading (LocalDate day)", "reading (java.time.LocalDate day)" })
    void suppliedOverloadRecognizesJavaTypesOutsideImplicitImports(String signature) {
        String brief = "Supply Meter." + signature + ".";
        var goals = new BriefLearningGoals(brief, List.of(new BriefLearningGoals.Goal("G1", brief)),
                List.of(new SuppliedDeclaration(brief, DeclarationScope.MEMBER, "Meter", "reading")));
        assertThat(BriefScaffoldingGate.checkSpecification(goals, specification("public int reading(java.time.LocalDate date);")).findings()).isEmpty();
        assertThat(BriefScaffoldingGate.checkSpecification(goals, specification("")).findings()).hasSize(1);
        assertThat(BriefScaffoldingGate.checkSpecification(goals, specification("/** @studentCreates */ public int reading(java.time.LocalDate date);")).findings()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = { "java.util.Date", "Date", "other.Date" })
    void qualifiedTypesKeepTheirIdentityWhenTheSimpleNameCollides(String type) {
        String brief = "Supply Meter.reading(" + type + " day).";
        var goals = new BriefLearningGoals(brief, List.of(new BriefLearningGoals.Goal("G1", brief)),
                List.of(new SuppliedDeclaration(brief, DeclarationScope.MEMBER, "Meter", "reading")));
        assertThat(BriefScaffoldingGate.checkSpecification(goals, specification("public int reading(java.sql.Date day);")).findings()).hasSize(1);
    }

    @Test
    void publicDefaultConstructorIsAvailableOnlyIfNoConstructorIsDeclared() {
        String brief = "Supply Meter().";
        var goals = new BriefLearningGoals(brief, List.of(new BriefLearningGoals.Goal("G1", brief)),
                List.of(new SuppliedDeclaration(brief, DeclarationScope.MEMBER, "Meter", "Meter")));
        assertThat(BriefScaffoldingGate.checkSpecification(goals, specification("")).findings()).isEmpty();
        assertThat(BriefScaffoldingGate.checkSpecification(goals, specification("public Meter(int initial);")).findings()).hasSize(1);
        assertThat(BriefScaffoldingGate.checkSpecification(goals, specification("/** @studentCreates */ public Meter();")).findings()).hasSize(1);
    }

    @Test
    void aQuotedSignatureCannotFallBackToAnyOtherOverload() {
        String brief = "Supply Meter(final int initial) and reading().";
        var goals = new BriefLearningGoals(brief, List.of(new BriefLearningGoals.Goal("G1", brief)),
                List.of(new SuppliedDeclaration(brief, DeclarationScope.MEMBER, "Meter", "Meter"), new SuppliedDeclaration(brief, DeclarationScope.MEMBER, "Meter", "reading")));
        assertThat(BriefScaffoldingGate.checkSpecification(goals, specification("public Meter(int start);")).findings()).isEmpty();
        String wrong = specification("public Meter(); /** @studentCreates */ public Meter(int start);").replace("reading()", "reading(int index)");
        assertThat(BriefScaffoldingGate.checkSpecification(goals, wrong).findings()).hasSize(2);
    }

    @Test
    void aNamedOverloadCanUseTypeOnlyParameters() {
        String brief = "Supply reading(String). Students add reading(int).";
        var goals = new BriefLearningGoals(brief, List.of(new BriefLearningGoals.Goal("G1", "Students add reading(int).")),
                List.of(new SuppliedDeclaration("Supply reading(String).", DeclarationScope.MEMBER, "Meter", "reading")));
        String supplied = specification("/** @studentCreates */ public int reading(int index);").replace("reading()", "reading(String label)");
        String reversed = specification("public int reading(int index);").replace("public int reading();", "/** @studentCreates */ public int reading(String label);");
        assertThat(BriefScaffoldingGate.checkSpecification(goals, supplied).findings()).isEmpty();
        assertThat(BriefScaffoldingGate.checkSpecification(goals, reversed).findings()).singleElement().asString().contains("reading(String)");
    }

    @Test
    void aSuppliedConstructorMayCoexistWithALearnerCreatedOverload() {
        String brief = "Supply the Meter constructor. Add an overload.";
        var goals = new BriefLearningGoals(brief, List.of(new BriefLearningGoals.Goal("G1", "Add an overload.")),
                List.of(new SuppliedDeclaration("Supply the Meter constructor.", DeclarationScope.MEMBER, "Meter", "Meter")));
        String added = "/** @studentCreates */ public Meter(int initial);";
        assertThat(BriefScaffoldingGate.checkSpecification(goals, specification("public Meter(); " + added)).findings()).isEmpty();
        assertThat(BriefScaffoldingGate.checkSpecification(goals, specification(added)).findings()).singleElement().asString().contains("Meter");
    }

    @Test
    void aSuppliedOverloadCannotReplaceAddingTheFirstConstructor() {
        var result = BriefScaffoldingGate.checkSpecification(GOALS, specification("public Meter(int value);\npublic Meter();"));
        assertThat(result.complete()).isTrue();
        assertThat(result.findings()).singleElement().asString().contains("G1", "first explicit constructor");
    }

    @Test
    void aStudentCreatedConstructorLeavesAnExistingClassConstructorless() {
        var result = BriefScaffoldingGate.checkSpecification(GOALS, specification("/** @studentCreates */ public Meter(int value);"));
        assertThat(result.complete()).isTrue();
        assertThat(result.findings()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "public Meter() {}", "private Meter() {}", "public Meter(int value) {}" })
    void anActualStarterConstructorRemainsAReviewFindingEvenWithAnApprovedPlan(String suppliedConstructor) {
        var findings = BriefScaffoldingGate.artifactFindings(GOALS, specification("/** @studentCreates */ public Meter(int value);"),
                Map.of("sample/Meter.java", "public class Meter { " + suppliedConstructor + " }"),
                Map.of("sample/Meter.java", "public class Meter { public Meter(int value) {} }"));
        assertThat(findings).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(SpecFidelityReport.Kind.TEMPLATE_QUALITY_GAP);
            assertThat(finding.location().path()).isEqualTo("sample/Meter.java");
        });
    }

    @Test
    void anImplicitDefaultConstructorDoesNotCountAsSuppliedWork() {
        assertThat(BriefScaffoldingGate.artifactFindings(GOALS, specification("/** @studentCreates */ public Meter(int value);"), Map.of("Meter.java", "public class Meter {}"),
                Map.of("Meter.java", "public class Meter { public Meter(int value) {} }"))).isEmpty();
    }

    @Test
    void anUnavailableSpecificationCannotEraseTheSourceRequirement() {
        assertThat(BriefScaffoldingGate.artifactFindings(GOALS, null, Map.of(), Map.of())).singleElement().extracting(SpecFidelityReport.Finding::kind)
                .isEqualTo(SpecFidelityReport.Kind.QUALITY_REVIEW_UNAVAILABLE);
    }

    @Test
    void ordinaryOverloadingDoesNotAcquireAnUnstatedStartingState() {
        var goals = new BriefLearningGoals("Implement an overloaded constructor.", List.of(new BriefLearningGoals.Goal("G1", "Implement an overloaded constructor.")));
        assertThat(BriefScaffoldingGate.checkSpecification(goals, specification("public Meter(); public Meter(int value);")).findings()).isEmpty();
    }

    @Test
    void aWrongFrozenPlanRemainsAQualityFindingOnAnOtherwiseVerifiedDraft() {
        assertThat(BriefScaffoldingGate.artifactFindings(GOALS, specification("public Meter();"), Map.of(), Map.of())).singleElement().extracting(SpecFidelityReport.Finding::kind)
                .isEqualTo(SpecFidelityReport.Kind.SPECIFICATION_REVIEW_FINDING);
    }

    @Test
    void anAmbiguousOwnerIsUnknownInsteadOfAnApproval() {
        String specification = specification("/** @studentCreates */ public Meter(int value);").replace("| Meter | stubbed |", "| Meter | stubbed |\n| Gauge | stubbed |")
                .replace("```\n", "public class Gauge { /** @studentCreates */ public Gauge(int value); }\n```\n");
        assertThat(BriefScaffoldingGate.checkSpecification(GOALS, specification).complete()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { "given", "stubbed", "student-creates" })
    void learnerTestAuthoringCannotBeReplacedBySuppliedTests(String ownership) {
        String brief = "Write unit tests that detect faults.";
        var goals = new BriefLearningGoals(brief,
                List.of(new BriefLearningGoals.Goal("G1", brief, ConstructorBaseline.UNSPECIFIED, BriefLearningGoals.LearnerArtifact.TEST_SUITE)));
        String specification = """
                ## Design
                | Type | Template status |
                | --- | --- |
                | Checks | %s |
                ## Public API
                ```java
                import org.junit.jupiter.api.Test;
                public class Checks {
                    @Test public void rejectsFault();
                }
                ```
                """.formatted(ownership);
        var result = BriefScaffoldingGate.checkSpecification(goals, specification);
        assertThat(result.complete()).isTrue();
        if ("given".equals(ownership)) {
            assertThat(result.findings()).singleElement().asString().contains("no learner-owned JUnit test method");
        }
        else {
            assertThat(result.findings()).isEmpty();
        }
    }

    @Test
    void anImplementationStubCannotSatisfyATestAuthoringGoal() {
        String brief = "Write unit tests.";
        var goals = new BriefLearningGoals(brief,
                List.of(new BriefLearningGoals.Goal("G1", brief, ConstructorBaseline.UNSPECIFIED, BriefLearningGoals.LearnerArtifact.TEST_SUITE)));
        assertThat(BriefScaffoldingGate.checkSpecification(goals, specification("public Meter();")).findings()).singleElement().asString()
                .contains("no learner-owned JUnit test method");
    }

    @Test
    void declaredLearnerTestsThatAreSuppliedUnchangedCannotSilentlySatisfyTheGoal() {
        String brief = "Write unit tests.";
        var goals = new BriefLearningGoals(brief,
                List.of(new BriefLearningGoals.Goal("G1", brief, ConstructorBaseline.UNSPECIFIED, BriefLearningGoals.LearnerArtifact.TEST_SUITE)));
        String specification = """
                ## Design
                | Type | Template status |
                | --- | --- |
                | Checks | stubbed |
                ## Public API
                ```java
                import org.junit.jupiter.api.Test;
                public class Checks { @Test public void verifiesResult(); }
                ```
                """;
        String source = "import org.junit.jupiter.api.Test; public class Checks { @Test public void verifiesResult() { org.junit.jupiter.api.Assertions.assertTrue(true); } }";
        var findings = BriefScaffoldingGate.artifactFindings(goals, specification, Map.of("src/Checks.java", source), Map.of("src/Checks.java", source));
        assertThat(findings).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(SpecFidelityReport.Kind.QUALITY_REVIEW_UNAVAILABLE);
            assertThat(finding.detail()).contains("no changed executable JUnit test body");
        });
        String starter = source.replace("org.junit.jupiter.api.Assertions.assertTrue(true);", "");
        assertThat(BriefScaffoldingGate.artifactFindings(goals, specification, Map.of("src/Checks.java", starter), Map.of("src/Checks.java", source))).isEmpty();
    }

}
