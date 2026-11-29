package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.topic;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.assertj.core.api.InstanceOfAssertFactories;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.ScaFeedback;
import de.tum.cit.aet.artemis.assessment.domain.TestCaseFeedback;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.buildagent.dto.BuildResult;
import de.tum.cit.aet.artemis.buildagent.dto.LocalCIJobDTO;
import de.tum.cit.aet.artemis.buildagent.dto.LocalCITestJobDTO;
import de.tum.cit.aet.artemis.buildagent.service.parser.TestResultXmlParser;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.localci.service.LocalCIResultService;
import de.tum.cit.aet.artemis.programming.AbstractProgrammingIntegrationIndependentTest;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCaseType;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.domain.StaticCodeAnalysisTool;
import de.tum.cit.aet.artemis.programming.dto.BuildResultNotification;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseTestCaseResponseDTO;
import de.tum.cit.aet.artemis.programming.dto.StaticCodeAnalysisIssue;
import de.tum.cit.aet.artemis.programming.dto.StaticCodeAnalysisReportDTO;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTaskTestRepository;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;

class ProgrammingExerciseFeedbackCreationServiceTest extends AbstractProgrammingIntegrationIndependentTest {

    private ProgrammingExercise programmingExercise;

    @Autowired
    private ProgrammingExerciseTaskTestRepository taskRepository;

    private LocalCIResultService localCIResultService;

    @BeforeEach
    void init() {
        // built by hand: the independent test base does not enable the LocalCI profile that provides the bean
        localCIResultService = new LocalCIResultService(feedbackCreationService, testCaseRepository, programmingExerciseBuildConfigRepository);
        Course course = programmingExerciseUtilService.addCourseWithOneProgrammingExercise();
        programmingExercise = (ProgrammingExercise) course.getExercises().iterator().next();
        programmingExercise.setProgrammingLanguage(ProgrammingLanguage.JAVA);
        programmingExercise.setProjectType(ProjectType.PLAIN_MAVEN);
        programmingExercise = programmingExerciseRepository.save(programmingExercise);
        programmingExerciseUtilService.addTestCasesToProgrammingExercise(programmingExercise);
    }

    private String createFeedbackFromTestCase(String testName, List<String> testMessages, boolean successful) {
        // pass all test cases (not only active ones) so that the message-processing pipeline is exercised
        // regardless of the fixture's active flags
        var testCases = testCaseRepository.findByExerciseId(programmingExercise.getId());
        return feedbackCreationService.createFeedbackFromTestCase(testName, testMessages, successful, programmingExercise, testCases).map(TestCaseFeedback::getMessageText)
                .orElse(null);
    }

    @Test
    void createFeedbackFromTestCaseCombineMultiple() {
        String msg1 = """
                java.lang.AssertionError: expected:
                    4
                but was:
                    5""";
        String msg2 = """
                org.opentest4j.AssertionFailedError: Message2
                with additions""";
        String msg3 = """
                org.opentest4j.AssertionFailedError:\s
                message is only here on the next line:
                  expected:
                    []
                  to contain:
                    ["Java"]""";

        String actualFeedback = createFeedbackFromTestCase("test1", List.of(msg1, msg2, msg3), false);

        assertThat(actualFeedback).isEqualTo("""
                expected:
                    4
                but was:
                    5

                Message2
                with additions

                message is only here on the next line:
                  expected:
                    []
                  to contain:
                    ["Java"]""");

    }

    @Test
    void createFeedbackFromTestCaseMatchMultiple() {
        String msgMatchMultiple = """
                java.lang.AssertionError: expected:
                    4
                but was:
                    5
                org.opentest4j.AssertionFailedError: expected:
                    something else""";
        programmingExercise.setProgrammingLanguage(ProgrammingLanguage.KOTLIN);
        programmingExercise.setProjectType(null);
        programmingExercise = programmingExerciseRepository.save(programmingExercise);
        String actualFeedback = createFeedbackFromTestCase("test2", List.of(msgMatchMultiple), false);
        assertThat(actualFeedback).isEqualTo("""
                expected:
                    4
                but was:
                    5
                expected:
                    something else""");
    }

    @Test
    void createFeedbackFromTestCaseRemovesExceptionNamesOfAres1AndAres2() {
        String msgAres = """
                de.tum.in.test.api.util.UnexpectedExceptionError: Unexpected exception in Ares 1
                de.tum.cit.ase.ares.api.util.UnexpectedExceptionError: Unexpected exception in Ares 2""";
        String actualFeedback = createFeedbackFromTestCase("test1", List.of(msgAres), false);
        assertThat(actualFeedback).isEqualTo("""
                Unexpected exception in Ares 1
                Unexpected exception in Ares 2""");
    }

    @Test
    void createFeedbackFromTestCaseUnchanged() {
        String msgUnchanged = "Should not be changed";
        String actualFeedback = createFeedbackFromTestCase("test3", List.of(msgUnchanged), false);
        assertThat(actualFeedback).isEqualTo(msgUnchanged);

    }

    @Test
    void createFeedbackFromTestCaseWithStackTrace() {
        String msgWithStackTrace = """
                org.opentest4j.AssertionFailedError: the expected method 'getDates' of the class 'Context' with no parameters was not found or is named wrongly.
                \tat test.MethodTest.checkMethods(MethodTest.java:129)
                \tat test.MethodTest.testMethods(MethodTest.java:72)
                \tat test.MethodTest.lambda$0(MethodTest.java:52)""";
        String actualFeedback = createFeedbackFromTestCase("test1", List.of(msgWithStackTrace), false);
        assertThat(actualFeedback).isEqualTo("the expected method 'getDates' of the class 'Context' with no parameters was not found or is named wrongly.");
    }

    @Test
    void createFeedbackFromTestCaseWithStackTraceAndCause() {
        String msgWithStackTrace = """
                org.springframework.orm.jpa.JpaSystemException: org.springframework.orm.jpa.JpaSystemException: null index column for collection: de.tum.cit.aet.artemis.domain.exam.Exam.exerciseGroups
                \tat org.springframework.orm.jpa.vendor.HibernateJpaDialect.convertHibernateAccessException(HibernateJpaDialect.java:353)
                \tat org.springframework.orm.jpa.vendor.HibernateJpaDialect.translateExceptionIfPossible(HibernateJpaDialect.java:255)
                \tat org.springframework.orm.jpa.AbstractEntityManagerFactoryBean.translateExceptionIfPossible(AbstractEntityManagerFactoryBean.java:528)
                \tat org.springframework.dao.support.ChainedPersistenceExceptionTranslator.translateExceptionIfPossible(ChainedPersistenceExceptionTranslator.java:61)
                \tat org.springframework.dao.support.DataAccessUtils.translateIfNecessary(DataAccessUtils.java:242)
                Caused by: org.hibernate.HibernateException: null index column for collection: de.tum.cit.aet.artemis.domain.exam.Exam.exerciseGroups
                \tat org.hibernate.persister.collection.AbstractCollectionPersister.readIndex(AbstractCollectionPersister.java:874)
                \tat org.hibernate.collection.internal.PersistentList.readFrom(PersistentList.java:401)
                \tat org.hibernate.loader.plan.exec.process.internal.CollectionReferenceInitializerImpl.finishUpRow(CollectionReferenceInitializerImpl.java:76)
                \tat org.hibernate.loader.plan.exec.process.internal.AbstractRowReader.readRow(AbstractRowReader.java:125)
                \tat org.hibernate.loader.plan.exec.process.internal.ResultSetProcessorImpl.extractRows(ResultSetProcessorImpl.java:157)
                \tat org.hibernate.loader.plan.exec.process.internal.ResultSetProcessorImpl.extractResults(ResultSetProcessorImpl.java:94)""";
        String actualFeedback = createFeedbackFromTestCase("test1", List.of(msgWithStackTrace), false);
        assertThat(actualFeedback).isEqualTo(
                "org.springframework.orm.jpa.JpaSystemException: org.springframework.orm.jpa.JpaSystemException: null index column for collection: de.tum.cit.aet.artemis.domain.exam.Exam.exerciseGroups");
    }

    @Test
    void createFeedbackFromTestCaseOfAssertJ() {
        String msgWithStackTrace = """
                org.opentest4j.AssertionFailedError:\s
                Expecting:
                 <"expected:
                    4
                but was:XXXXXXXXXXXXX
                    5
                expected:
                    something else">
                to be equal to:
                 <"expected:
                    4
                but was:
                    5
                expected:
                    something else">
                but was not.
                \tat java.base/jdk.internal.reflect.NativeConstructorAccessorImpl.newInstance0(Native Method)
                \tat java.base/jdk.internal.reflect.NativeConstructorAccessorImpl.newInstance(NativeConstructorAccessorImpl.java:64)
                \tat java.base/jdk.internal.reflect.DelegatingConstructorAccessorImpl.newInstance(DelegatingConstructorAccessorImpl.java:45)
                \tat java.base/java.lang.reflect.Constructor.newInstanceWithCaller(Constructor.java:500)
                \tat de.tum.cit.aet.artemis.FeedbackServiceTest.createFeedbackFromTestCaseMatchMultiple(FeedbackServiceTest.java:66)
                """;
        String actualFeedback = createFeedbackFromTestCase("test1", List.of(msgWithStackTrace), false);
        assertThat(actualFeedback).isEqualTo("""
                Expecting:
                 <"expected:
                    4
                but was:XXXXXXXXXXXXX
                    5
                expected:
                    something else">
                to be equal to:
                 <"expected:
                    4
                but was:
                    5
                expected:
                    something else">
                but was not.""");
    }

    @Test
    void createTimeoutFeedback() {
        String msgWithStackTrace = """
                org.opentest4j.AssertionFailedError: execution timed out after 1 s
                \tat de.tum.in.test.api.localization.Messages.localizedFailure(Messages.java:34)
                \tat de.tum.in.test.api.internal.TimeoutUtils.generateTimeoutFailure(TimeoutUtils.java:79)
                \tat de.tum.in.test.api.internal.TimeoutUtils.executeWithTimeout(TimeoutUtils.java:72)
                \tat de.tum.in.test.api.internal.TimeoutUtils.performTimeoutExecution(TimeoutUtils.java:42)
                """;
        String actualFeedback = createFeedbackFromTestCase("test1", List.of(msgWithStackTrace), false);
        assertThat(actualFeedback)
                .isEqualTo("The test case execution timed out. This indicates issues in your code such as endless loops, issues with recursion or really slow performance. "
                        + "Please carefully review your code to avoid such issues. In case you are absolutely sure that there are no issues like this, please contact your instructor to check the setup of the test.\n"
                        + "Exception message: execution timed out after 1 s");
    }

    @Test
    void createFeedbackFromTestCaseSuccessfulWithMessage() {
        String msg = "success\nmessage";
        assertThat(createFeedbackFromTestCase("test1", List.of(msg), true)).isEqualTo("success\nmessage");
    }

    @Test
    void createFeedbackFromTestCaseSuccessfulNoMessage() {
        assertThat(createFeedbackFromTestCase("test1", List.of(), true)).isNull();
    }

    private BuildResultNotification generateResult(List<String> successfulTests, List<String> failedTests) {
        return ProgrammingExerciseFactory.generateTestResultDTO(null, "SOLUTION", null, programmingExercise.getProgrammingLanguage(), false, successfulTests, failedTests, null,
                null, null);
    }

    /**
     * The grading table subscribes to {@code /topic/programming-exercises/{id}/test-cases} and replaces its rows with
     * whatever arrives there, so the push has to carry the same projection as the REST read that fills the table
     * ({@link ProgrammingExerciseTestCaseResponseDTO}) and not the {@link ProgrammingExerciseTestCase} entity: the
     * entity would drag its exercise and task sub-graphs onto the wire and hand the table a different row shape than
     * the one it loaded.
     */
    @Test
    void shouldBroadcastChangedTestCasesAsResponseDTOs() {
        // start from no test cases so the build result changes them and the push happens
        testCaseRepository.deleteAll(testCaseRepository.findByExerciseId(programmingExercise.getId()));
        var buildResult = generateResult(List.of("test1"), List.of("test2"));

        feedbackCreationService.extractTestCasesFromResultAndBroadcastUpdates(buildResult, programmingExercise);

        var payloadCaptor = ArgumentCaptor.forClass(Object.class);
        verify(websocketMessagingService).sendMessage(topic("/topic/programming-exercises/" + programmingExercise.getId() + "/test-cases"), payloadCaptor.capture());

        Map<String, Long> testCaseIds = testCaseRepository.findByExerciseId(programmingExercise.getId()).stream()
                .collect(Collectors.toMap(ProgrammingExerciseTestCase::getTestName, ProgrammingExerciseTestCase::getId));
        // spelled out rather than mapped through ProgrammingExerciseTestCaseResponseDTO#of: this pins the field set the
        // grading table reads, including the 1.0 / 0.0 bonus defaults the entity getters substitute
        var expected = List.of(
                new ProgrammingExerciseTestCaseResponseDTO(testCaseIds.get("test1"), "test1", 1.0, 1.0, 0.0, true, Visibility.ALWAYS, ProgrammingExerciseTestCaseType.BEHAVIORAL),
                new ProgrammingExerciseTestCaseResponseDTO(testCaseIds.get("test2"), "test2", 1.0, 1.0, 0.0, true, Visibility.ALWAYS, ProgrammingExerciseTestCaseType.BEHAVIORAL));
        assertThat(payloadCaptor.getValue()).asInstanceOf(InstanceOfAssertFactories.iterable(Object.class)).hasOnlyElementsOfType(ProgrammingExerciseTestCaseResponseDTO.class)
                .containsExactlyInAnyOrderElementsOf(expected);
    }

    @Test
    void shouldSetAllTestCasesToInactiveIfFeedbackListIsEmpty() {
        var result = generateResult(List.of(), List.of());
        feedbackCreationService.generateTestCasesFromBuildResult(result, programmingExercise);

        Set<ProgrammingExerciseTestCase> testCases = testCaseRepository.findByExerciseId(programmingExercise.getId());
        assertThat(testCases).hasSize(3).noneMatch(ProgrammingExerciseTestCase::isActive);
    }

    @Test
    void shouldUpdateActiveFlagsOfTestCases() {
        var result = generateResult(List.of("test1", "test2"), List.of("test4", "test5"));
        feedbackCreationService.generateTestCasesFromBuildResult(result, programmingExercise);

        Set<ProgrammingExerciseTestCase> testCases = testCaseRepository.findByExerciseId(programmingExercise.getId());
        assertThat(testCases).hasSize(5).allMatch(testCase -> {
            if ("test3".equals(testCase.getTestName())) {
                return !testCase.isActive();
            }
            else {
                return testCase.isActive();
            }
        });
    }

    @ParameterizedTest
    @CsvSource({ "false,JAVA", "true,JAVA", "false,C", "true,C" })
    void shouldClassifyDisappearingLegacyDefaultCases(boolean localCI, ProgrammingLanguage language) {
        programmingExercise.setProgrammingLanguage(language);
        programmingExerciseRepository.save(programmingExercise);
        var originalCases = testCaseRepository.findByExerciseId(programmingExercise.getId());
        var structuralCase = originalCases.stream().filter(testCase -> "test3".equals(testCase.getTestName())).findFirst().orElseThrow();
        structuralCase.setTestName("testMethods[Legacy]");
        testCaseRepository.save(structuralCase);
        assertThat(originalCases).allSatisfy(testCase -> assertThat(testCase.getType()).isEqualTo(ProgrammingExerciseTestCaseType.DEFAULT));
        Map<String, Long> originalIds = originalCases.stream().collect(Collectors.toMap(ProgrammingExerciseTestCase::getTestName, ProgrammingExerciseTestCase::getId));

        BuildResultNotification buildResult = localCI
                ? new BuildResult("main", "solution", "tests", false, null, List.of(new LocalCIJobDTO(List.of(), List.of(new LocalCITestJobDTO("test2", List.of())))), List.of(),
                        List.of(), false, 1)
                : generateResult(List.of("test2"), List.of());
        feedbackCreationService.generateTestCasesFromBuildResult(buildResult, programmingExercise);

        var persistedCases = testCaseRepository.findByExerciseId(programmingExercise.getId());
        assertThat(persistedCases).hasSize(3).allSatisfy(testCase -> {
            assertThat(testCase.getId()).isEqualTo(originalIds.get(testCase.getTestName()));
            assertThat(testCase.isActive()).isEqualTo("test2".equals(testCase.getTestName()));
            var expectedType = language != ProgrammingLanguage.JAVA ? ProgrammingExerciseTestCaseType.DEFAULT
                    : "testMethods[Legacy]".equals(testCase.getTestName()) ? ProgrammingExerciseTestCaseType.STRUCTURAL : ProgrammingExerciseTestCaseType.BEHAVIORAL;
            assertThat(testCase.getType()).isEqualTo(expectedType);
        });
        assertThat(persistedCases).filteredOn(testCase -> "testMethods[Legacy]".equals(testCase.getTestName())).singleElement().satisfies(testCase -> {
            assertThat(testCase.getWeight()).isEqualTo(3.0);
            assertThat(testCase.getVisibility()).isEqualTo(Visibility.AFTER_DUE_DATE);
            assertThat(testCase.getBonusMultiplier()).isEqualTo(1.0);
            assertThat(testCase.getBonusPoints()).isZero();
        });
    }

    @Test
    void shouldCreateSkippedTestFeedbackWithReasonAndNotExecutedSemantics() {
        Set<ProgrammingExerciseTestCase> testCases = testCaseRepository.findByExerciseId(programmingExercise.getId());
        var result = new Result();

        var withReason = feedbackCreationService.createSkippedTestFeedback("test1", List.of("Disabled: flaky"), testCases, result).orElseThrow();
        assertThat(withReason.isPositive()).isNull();
        assertThat(withReason.getMessageText()).isEqualTo("This test was skipped, so it did not run. Reason: Disabled: flaky");

        var withoutReason = feedbackCreationService.createSkippedTestFeedback("test2", List.of(), testCases, result).orElseThrow();
        assertThat(withoutReason.isPositive()).isNull();
        assertThat(withoutReason.getMessageText()).isEqualTo("This test was skipped, so it did not run.");

        // A skipped test the exercise does not know yields no feedback, like any other unknown test.
        assertThat(feedbackCreationService.createSkippedTestFeedback("aTestTheExerciseDoesNotKnow", List.of(), testCases, result)).isEmpty();

        // A test that already has feedback, e.g. because it also ran, gets none, so it does not count as a duplicate test case.
        result.addTestCaseFeedback(withReason);
        assertThat(feedbackCreationService.createSkippedTestFeedback("test1", List.of(), testCases, result)).isEmpty();
    }

    @Test
    void shouldGenerateNewTestCases() {
        // We do not want to use the test cases generated in the setup
        testCaseRepository.deleteAll(testCaseRepository.findByExerciseId(programmingExercise.getId()));

        var result = generateResult(List.of("test1", "test2"), List.of());
        feedbackCreationService.generateTestCasesFromBuildResult(result, programmingExercise);

        Set<ProgrammingExerciseTestCase> testCases = testCaseRepository.findByExerciseId(programmingExercise.getId());
        assertThat(testCases).hasSize(2);

        assertThat(testCases.stream().allMatch(ProgrammingExerciseTestCase::isActive)).isTrue();
    }

    @Test
    void shouldNormalizeLongTestNamesForJenkinsBuildResults() {
        assertLongTestNamesRemainDistinctAndMatchFeedback(false);
    }

    @Test
    void shouldNormalizeLongTestNamesForLocalCIBuildResults() {
        assertLongTestNamesRemainDistinctAndMatchFeedback(true);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void shouldKeepLongStructuralTestNamesClassifiedAndMatched(boolean localCI) {
        testCaseRepository.deleteAll(testCaseRepository.findByExerciseId(programmingExercise.getId()));
        String commonPrefix = "testMethods[" + "a".repeat(250);
        String successfulName = commonPrefix + "First]";
        String failedName = commonPrefix + "Second]";
        String shortStructuralName = "testClass[Example]";
        String shortBehavioralName = "testBehavior";
        BuildResultNotification buildResult = localCI
                ? new BuildResult("main", "solution", "tests", false, null,
                        List.of(new LocalCIJobDTO(List.of(new LocalCITestJobDTO(failedName, List.of("Assertion failed"))),
                                List.of(new LocalCITestJobDTO(successfulName, List.of()), new LocalCITestJobDTO(shortStructuralName, List.of()),
                                        new LocalCITestJobDTO(shortBehavioralName, List.of())))),
                        List.of(), List.of(), false, 1)
                : generateResult(List.of(successfulName, shortStructuralName, shortBehavioralName), List.of(failedName));

        feedbackCreationService.generateTestCasesFromBuildResult(buildResult, programmingExercise);
        Set<ProgrammingExerciseTestCase> testCases = testCaseRepository.findByExerciseId(programmingExercise.getId());
        assertThat(testCases).hasSize(4);
        var successfulFeedback = feedbackCreationService.createFeedbackFromTestCase(successfulName, List.of(), true, programmingExercise, testCases).orElseThrow();
        var failedFeedback = feedbackCreationService.createFeedbackFromTestCase(failedName, List.of("Assertion failed"), false, programmingExercise, testCases).orElseThrow();
        assertThat(successfulFeedback.getTestCase().getType()).isEqualTo(ProgrammingExerciseTestCaseType.STRUCTURAL);
        assertThat(failedFeedback.getTestCase().getType()).isEqualTo(ProgrammingExerciseTestCaseType.STRUCTURAL);
        assertThat(successfulFeedback.getTestCase().getId()).isNotEqualTo(failedFeedback.getTestCase().getId());
        assertThat(successfulFeedback.isPositive()).isTrue();
        assertThat(failedFeedback.isPositive()).isFalse();
        assertThat(failedFeedback.getMessageText()).isEqualTo("Assertion failed");
        assertThat(testCases).filteredOn(testCase -> shortStructuralName.equals(testCase.getTestName())).singleElement().extracting(ProgrammingExerciseTestCase::getType)
                .isEqualTo(ProgrammingExerciseTestCaseType.STRUCTURAL);
        assertThat(testCases).filteredOn(testCase -> shortBehavioralName.equals(testCase.getTestName())).singleElement().extracting(ProgrammingExerciseTestCase::getType)
                .isEqualTo(ProgrammingExerciseTestCaseType.BEHAVIORAL);

        Map<Long, ProgrammingExerciseTestCaseType> originalTypes = testCases.stream()
                .collect(Collectors.toMap(ProgrammingExerciseTestCase::getId, ProgrammingExerciseTestCase::getType));
        feedbackCreationService.generateTestCasesFromBuildResult(generateResult(List.of(), List.of()), programmingExercise);
        assertThat(testCaseRepository.findByExerciseId(programmingExercise.getId())).allSatisfy(testCase -> {
            assertThat(testCase.isActive()).isFalse();
            assertThat(testCase.getType()).isEqualTo(originalTypes.get(testCase.getId()));
        });
        feedbackCreationService.generateTestCasesFromBuildResult(buildResult, programmingExercise);
        assertThat(testCaseRepository.findByExerciseId(programmingExercise.getId())).allSatisfy(testCase -> {
            assertThat(testCase.isActive()).isTrue();
            assertThat(testCase.getType()).isEqualTo(originalTypes.get(testCase.getId()));
        });
    }

    @Test
    void shouldBindLongTestNameInProblemStatementToPersistedCase() {
        testCaseRepository.deleteAll(testCaseRepository.findByExerciseId(programmingExercise.getId()));
        String originalName = "testMethods[" + "a".repeat(250) + "]";
        programmingExercise.setProblemStatement("[task][Structure](" + originalName + ")");
        programmingExerciseRepository.save(programmingExercise);

        feedbackCreationService.generateTestCasesFromBuildResult(generateResult(List.of(originalName), List.of()), programmingExercise);

        var persistedTestCase = testCaseRepository.findByExerciseId(programmingExercise.getId()).iterator().next();
        assertThat(taskRepository.findByExerciseIdWithTestCases(programmingExercise.getId())).singleElement().satisfies(task -> {
            assertThat(task.getTaskName()).isEqualTo("Structure");
            assertThat(task.getTestCases()).extracting(ProgrammingExerciseTestCase::getId).containsExactly(persistedTestCase.getId());
        });
        assertThat(programmingExerciseRepository.findById(programmingExercise.getId()).orElseThrow().getProblemStatement())
                .isEqualTo("[task][Structure](<testid>" + persistedTestCase.getId() + "</testid>)");
    }

    @ParameterizedTest
    @CsvSource({ "Type,type,true", "İ,i,true", "ß,SS,false" })
    void shouldPreserveLongTestIdentityForEquivalentCaseChanges(String originalArgument, String renamedArgument, boolean sameTest) {
        testCaseRepository.deleteAll(testCaseRepository.findByExerciseId(programmingExercise.getId()));
        // Only the tail, beyond the stored prefix, changes. Case equivalence must match isSameTestCase even for Unicode.
        String commonPrefix = "parameterized(" + "x".repeat(260);
        String originalName = commonPrefix + originalArgument + ")";
        String renamedName = commonPrefix + renamedArgument + ")";
        feedbackCreationService.generateTestCasesFromBuildResult(generateResult(List.of(originalName), List.of()), programmingExercise);
        var originalTestCase = testCaseRepository.findByExerciseId(programmingExercise.getId()).iterator().next();
        originalTestCase.setWeight(3.25);
        originalTestCase.setBonusMultiplier(1.5);
        originalTestCase.setBonusPoints(0.25);
        originalTestCase.setVisibility(Visibility.AFTER_DUE_DATE);
        testCaseRepository.save(originalTestCase);

        feedbackCreationService.generateTestCasesFromBuildResult(generateResult(List.of(renamedName), List.of()), programmingExercise);

        var testCases = testCaseRepository.findByExerciseId(programmingExercise.getId());
        assertThat(testCases).hasSize(sameTest ? 1 : 2);
        var renamedFeedback = feedbackCreationService.createFeedbackFromTestCase(renamedName, List.of(), true, programmingExercise, testCases).orElseThrow();
        var activeTestCase = renamedFeedback.getTestCase();
        assertThat(activeTestCase.isActive()).isTrue();
        if (sameTest) {
            assertThat(activeTestCase.getId()).isEqualTo(originalTestCase.getId());
            assertThat(activeTestCase.getWeight()).isEqualTo(3.25);
            assertThat(activeTestCase.getBonusMultiplier()).isEqualTo(1.5);
            assertThat(activeTestCase.getBonusPoints()).isEqualTo(0.25);
            assertThat(activeTestCase.getVisibility()).isEqualTo(Visibility.AFTER_DUE_DATE);
        }
        else {
            assertThat(activeTestCase.getId()).isNotEqualTo(originalTestCase.getId());
            assertThat(activeTestCase.getWeight()).isEqualTo(1.0);
            assertThat(testCases).filteredOn(testCase -> testCase.getId().equals(originalTestCase.getId())).singleElement()
                    .satisfies(testCase -> assertThat(testCase.isActive()).isFalse());
        }
    }

    private void assertLongTestNamesRemainDistinctAndMatchFeedback(boolean localCI) {
        testCaseRepository.deleteAll(testCaseRepository.findByExerciseId(programmingExercise.getId()));
        // Put a supplementary character at the shortening boundary, and distinguish the names only after 255 characters.
        String commonPrefix = "parameterized(" + "x".repeat(175) + "😀" + "x".repeat(100);
        String successfulName = commonPrefix + "first argument)";
        String failedName = commonPrefix + "second argument)";
        BuildResultNotification buildResult = localCI
                ? new BuildResult("main", "solution", "tests", false, null,
                        List.of(new LocalCIJobDTO(List.of(new LocalCITestJobDTO(failedName, List.of("Assertion failed"))),
                                List.of(new LocalCITestJobDTO(successfulName, List.of())))),
                        List.of(), List.of(), false, 1)
                : generateResult(List.of(successfulName), List.of(failedName));

        feedbackCreationService.generateTestCasesFromBuildResult(buildResult, programmingExercise);

        Set<ProgrammingExerciseTestCase> testCases = testCaseRepository.findByExerciseId(programmingExercise.getId());
        assertThat(testCases).hasSize(2).allSatisfy(testCase -> {
            assertThat(testCase.getTestName()).startsWith("parameterized(").hasSizeLessThanOrEqualTo(255);
            assertThat(testCase.getTestName().codePoints().noneMatch(codePoint -> codePoint >= 0xD800 && codePoint <= 0xDFFF)).isTrue();
        });
        assertThat(testCases).extracting(ProgrammingExerciseTestCase::getTestName).doesNotHaveDuplicates();
        var successfulFeedback = feedbackCreationService.createFeedbackFromTestCase(successfulName, List.of(), true, programmingExercise, testCases).orElseThrow();
        var failedFeedback = feedbackCreationService.createFeedbackFromTestCase(failedName, List.of("Assertion failed"), false, programmingExercise, testCases).orElseThrow();
        assertThat(successfulFeedback.getTestCase().getId()).isNotEqualTo(failedFeedback.getTestCase().getId());
        assertThat(successfulFeedback.isPositive()).isTrue();
        assertThat(failedFeedback.isPositive()).isFalse();
        assertThat(failedFeedback.getMessageText()).isEqualTo("Assertion failed");

        Map<String, Long> originalIds = testCases.stream().collect(Collectors.toMap(ProgrammingExerciseTestCase::getTestName, ProgrammingExerciseTestCase::getId));
        assertThat(feedbackCreationService.generateTestCasesFromBuildResult(buildResult, programmingExercise)).isFalse();
        assertThat(testCaseRepository.findByExerciseId(programmingExercise.getId())).extracting(ProgrammingExerciseTestCase::getId)
                .containsExactlyInAnyOrderElementsOf(originalIds.values());
    }

    @Test
    void shouldPreserveTestNamesWithinDatabaseLimit() {
        testCaseRepository.deleteAll(testCaseRepository.findByExerciseId(programmingExercise.getId()));
        String maximumLengthName = "x".repeat(255);
        feedbackCreationService.generateTestCasesFromBuildResult(generateResult(List.of("shortTest", maximumLengthName), List.of()), programmingExercise);
        assertThat(testCaseRepository.findByExerciseId(programmingExercise.getId())).extracting(ProgrammingExerciseTestCase::getTestName).containsExactlyInAnyOrder("shortTest",
                maximumLengthName);
    }

    @Test
    void shouldPreserveSupplementaryCharactersWithinCharacterLimit() {
        testCaseRepository.deleteAll(testCaseRepository.findByExerciseId(programmingExercise.getId()));
        String maximumLengthName = "😀".repeat(127) + "x";
        feedbackCreationService.generateTestCasesFromBuildResult(generateResult(List.of(maximumLengthName), List.of()), programmingExercise);
        assertThat(testCaseRepository.findByExerciseId(programmingExercise.getId())).extracting(ProgrammingExerciseTestCase::getTestName).containsExactly(maximumLengthName);
    }

    @Test
    void shouldGenerateNewTestCasesWithVisibilityAlways() {
        programmingExercise.setExerciseGroup(null);

        testGenerateNewTestCases(programmingExercise, Visibility.ALWAYS);
    }

    @Test
    void shouldGenerateNewTestCasesWithVisibilityAfterDueDate() {
        ExerciseGroup exerciseGroup1 = examUtilService.addExerciseGroupWithExamAndCourse(true);
        // Moving the exercise into an exam means giving up its own course: an exercise belongs to one or the other.
        programmingExercise.setCourse(null);
        programmingExercise.setExerciseGroup(exerciseGroup1);
        programmingExercise = programmingExerciseRepository.save(programmingExercise);

        testGenerateNewTestCases(programmingExercise, Visibility.AFTER_DUE_DATE);
    }

    private void testGenerateNewTestCases(ProgrammingExercise programmingExercise, Visibility expectedVisibility) {
        // We do not want to use the test cases generated in the setup
        testCaseRepository.deleteAll(testCaseRepository.findByExerciseId(programmingExercise.getId()));

        var result = generateResult(List.of("test1", "test2"), List.of());
        feedbackCreationService.generateTestCasesFromBuildResult(result, programmingExercise);

        Set<ProgrammingExerciseTestCase> testCases = testCaseRepository.findByExerciseId(programmingExercise.getId());
        assertThat(testCases).hasSize(2);

        for (ProgrammingExerciseTestCase testCase : testCases) {
            assertThat(testCase.getVisibility()).isEqualTo(expectedVisibility);
        }
    }

    @Test
    void shouldFilterOutDuplicateTestCases() {
        // We do not want to use the test cases generated in the setup
        testCaseRepository.deleteAll(testCaseRepository.findByExerciseId(programmingExercise.getId()));

        var result = generateResult(List.of("test1"), List.of("generateTestsForAllClasses", "generateTestsForAllClasses", "generateTestsForAllClasses"));
        feedbackCreationService.generateTestCasesFromBuildResult(result, programmingExercise);

        Set<ProgrammingExerciseTestCase> testCases = testCaseRepository.findByExerciseId(programmingExercise.getId());
        assertThat(testCases).hasSize(2);
    }

    @Test
    void shouldPersistGenericApiChecksAsStructuralTests() {
        var result = generateResult(List.of("testClass[GenericApi:GenericLabBox]"), List.of("storesItems"));

        feedbackCreationService.generateTestCasesFromBuildResult(result, programmingExercise);

        var byName = testCaseRepository.findByExerciseId(programmingExercise.getId()).stream()
                .collect(Collectors.toMap(ProgrammingExerciseTestCase::getTestName, ProgrammingExerciseTestCase::getType));
        assertThat(byName).containsEntry("testClass[GenericApi:GenericLabBox]", ProgrammingExerciseTestCaseType.STRUCTURAL).containsEntry("storesItems",
                ProgrammingExerciseTestCaseType.BEHAVIORAL);
    }

    @Test
    void shouldMapStructuralTestCaseTypesCorrectly() {
        Set<ProgrammingExerciseTestCase> structuralTestCases = Set.of(new ProgrammingExerciseTestCase().testName("testClass[Policy]").exercise(programmingExercise),
                new ProgrammingExerciseTestCase().testName("testConstructors[BubbleSort]").exercise(programmingExercise),
                new ProgrammingExerciseTestCase().testName("testMethods[Context]").exercise(programmingExercise),
                new ProgrammingExerciseTestCase().testName("testAttributes[Starter]").exercise(programmingExercise));

        feedbackCreationService.setTestCaseType(structuralTestCases, ProgrammingLanguage.JAVA);
        assertThat(structuralTestCases).allMatch(testCase -> testCase.getType() == ProgrammingExerciseTestCaseType.STRUCTURAL);
    }

    @Test
    void shouldMapBehavioralTestCaseTypesCorrectly() {
        Set<ProgrammingExerciseTestCase> behavioralTestCases = Set.of(new ProgrammingExerciseTestCase().testName("testBubbleSort").exercise(programmingExercise),
                new ProgrammingExerciseTestCase().testName("testMergeSort").exercise(programmingExercise),
                new ProgrammingExerciseTestCase().testName("test13412").exercise(programmingExercise),
                new ProgrammingExerciseTestCase().testName("HiddenRandomTest").exercise(programmingExercise));

        feedbackCreationService.setTestCaseType(behavioralTestCases, ProgrammingLanguage.JAVA);
        assertThat(behavioralTestCases).allMatch(testCase -> testCase.getType() == ProgrammingExerciseTestCaseType.BEHAVIORAL);
    }

    @Test
    void shouldMapNonJavaTestsToDefaultTestCaseType() {
        Set<ProgrammingExerciseTestCase> testCases;

        for (ProgrammingLanguage language : ProgrammingLanguage.getEnabledLanguages()) {
            if (language == ProgrammingLanguage.JAVA) {
                continue;
            }
            testCases = Set.of(new ProgrammingExerciseTestCase().testName("testBubbleSort").exercise(programmingExercise),
                    new ProgrammingExerciseTestCase().testName("testMergeSort").exercise(programmingExercise),
                    new ProgrammingExerciseTestCase().testName("test13412").exercise(programmingExercise),
                    new ProgrammingExerciseTestCase().testName("HiddenRandomTest").exercise(programmingExercise));
            feedbackCreationService.setTestCaseType(testCases, language);
            assertThat(testCases).allMatch(testCase -> testCase.getType() == ProgrammingExerciseTestCaseType.DEFAULT);
        }
    }

    @Test
    void staticCodeAnalysisReportNotTruncatedFurther() {
        final StaticCodeAnalysisReportDTO scaReport = createStaticCodeAnalysisReportDTO();

        final List<ScaFeedback> scaFeedbacks = feedbackCreationService.createFeedbackFromStaticCodeAnalysisReports(List.of(scaReport));
        assertThat(scaFeedbacks).hasSize(1);

        final ScaFeedback scaFeedback = scaFeedbacks.getFirst();
        assertThat(scaFeedback.getMessageText()).hasSizeGreaterThan(Constants.FEEDBACK_DETAIL_TEXT_SOFT_MAX_LENGTH)
                .hasSizeLessThanOrEqualTo(Constants.FEEDBACK_DETAIL_TEXT_DATABASE_MAX_LENGTH);
    }

    @NonNull
    private static StaticCodeAnalysisReportDTO createStaticCodeAnalysisReportDTO() {
        final String longText = "0".repeat(Constants.FEEDBACK_DETAIL_TEXT_SOFT_MAX_LENGTH * 2);
        final StaticCodeAnalysisIssue scaIssue = new StaticCodeAnalysisIssue("some/long/file/Path.java", null, null, 0, 123, "RuleName", "scaCategory", longText, null, null);
        return new StaticCodeAnalysisReportDTO(StaticCodeAnalysisTool.CHECKSTYLE, List.of(scaIssue));
    }

    // --- errors of a whole test class (e.g. in @BeforeAll) ---

    private static final String OUTER = "de.tum.Outer";

    private static final String INNER = "de.tum.Outer$Inner";

    private static LocalCITestJobDTO testIn(String name, String testClass) {
        return new LocalCITestJobDTO(name, List.of(), testClass);
    }

    private static LocalCITestJobDTO classLevelFailure(String testClass, String message) {
        return new LocalCITestJobDTO("classMethod", List.of(message), testClass);
    }

    private BuildResult solutionBuildOf(LocalCITestJobDTO... tests) {
        return new BuildResult("main", "solution", "tests", false, null, List.of(new LocalCIJobDTO(List.of(), List.of(tests))), List.of(), List.of(), false, 1);
    }

    private void registerSolutionTests(LocalCITestJobDTO... tests) {
        testCaseRepository.deleteAll(testCaseRepository.findByExerciseId(programmingExercise.getId()));
        feedbackCreationService.generateTestCasesFromBuildResult(solutionBuildOf(tests), programmingExercise);
    }

    /** Registers one test in the outer class, one in its nested class, one in a class whose name merely starts like the outer one, and one in an unrelated class. */
    private void registerClassifiedSolutionTests() {
        registerSolutionTests(testIn("outerTest", OUTER), testIn("innerTest", INNER), testIn("siblingTest", "de.tum.OuterSibling"), testIn("otherTest", "de.tum.Other"));
    }

    /** Runs the class-level mapping for a build that reported the given failures (which match no test case) and, in addition, the given tests. */
    private void addFeedbackOfClassLevelFailures(Result result, List<LocalCITestJobDTO> failures, LocalCITestJobDTO... otherReportedTests) {
        var reportedTests = new ArrayList<>(failures);
        reportedTests.addAll(List.of(otherReportedTests));
        feedbackCreationService.addFeedbackForTestsOfFailedClasses(failures, reportedTests, testCaseRepository.findByExerciseIdAndActive(programmingExercise.getId(), true), result,
                programmingExercise);
    }

    private Map<String, TestCaseFeedback> feedbackByTestName(Result result) {
        return result.getTestCaseFeedbacks().stream().collect(Collectors.toMap(feedback -> feedback.getTestCase().getTestName(), feedback -> feedback));
    }

    private Result resultWithPassedTests(String... testNames) {
        var activeTestCases = testCaseRepository.findByExerciseIdAndActive(programmingExercise.getId(), true);
        var result = new Result();
        for (String testName : testNames) {
            feedbackCreationService.createFeedbackFromTestCase(testName, List.of(), true, programmingExercise, activeTestCases).ifPresent(result::addTestCaseFeedback);
        }
        return result;
    }

    @Test
    void classLevelFailureIsShownOnAllTestsOfTheClassAndItsNestedClasses() {
        registerClassifiedSolutionTests();
        var result = resultWithPassedTests("siblingTest", "otherTest");

        addFeedbackOfClassLevelFailures(result, List.of(classLevelFailure(OUTER, "java.lang.IllegalStateException: setup exploded")), testIn("siblingTest", "de.tum.OuterSibling"),
                testIn("otherTest", "de.tum.Other"));

        var feedback = feedbackByTestName(result);
        assertThat(feedback).containsOnlyKeys("outerTest", "innerTest", "siblingTest", "otherTest");
        assertThat(feedback.get("outerTest").isPositive()).isFalse();
        assertThat(feedback.get("outerTest").getMessageText()).contains("setup exploded");
        assertThat(feedback.get("innerTest").isPositive()).isFalse();
        assertThat(feedback.get("innerTest").getMessageText()).contains("setup exploded");
        assertThat(feedback.get("siblingTest").isPositive()).isTrue();
        assertThat(feedback.get("otherTest").isPositive()).isTrue();
    }

    @Test
    void failureInNestedClassLeavesTestsOfTheOuterClassAlone() {
        registerClassifiedSolutionTests();
        var result = resultWithPassedTests("outerTest", "siblingTest", "otherTest");

        addFeedbackOfClassLevelFailures(result, List.of(classLevelFailure(INNER, "nested setup exploded")), testIn("outerTest", OUTER),
                testIn("siblingTest", "de.tum.OuterSibling"), testIn("otherTest", "de.tum.Other"));

        var feedback = feedbackByTestName(result);
        assertThat(feedback.get("innerTest").isPositive()).isFalse();
        assertThat(feedback.get("innerTest").getMessageText()).contains("nested setup exploded");
        assertThat(feedback.get("outerTest").isPositive()).isTrue();
        assertThat(feedback).hasSize(4);
    }

    @Test
    void failureIsNotAClassErrorWhenOtherTestsOfTheClassReportedResults() {
        // e.g. a test that was renamed before the solution build registered the new name: its failure is an unknown test, and its message must not land on the old tests
        registerClassifiedSolutionTests();
        var result = resultWithPassedTests("outerTest");

        addFeedbackOfClassLevelFailures(result, List.of(new LocalCITestJobDTO("renamedTest", List.of("assertion failed"), OUTER)), testIn("outerTest", OUTER));

        assertThat(feedbackByTestName(result)).containsOnlyKeys("outerTest");
    }

    @Test
    void failureIsNotAClassErrorWhenATestOfANestedClassReportedResults() {
        registerClassifiedSolutionTests();
        var result = resultWithPassedTests("innerTest");

        addFeedbackOfClassLevelFailures(result, List.of(classLevelFailure(OUTER, "after-all failed")), testIn("innerTest", INNER));

        assertThat(feedbackByTestName(result)).containsOnlyKeys("innerTest");
    }

    @Test
    void failureIsNotAClassErrorWhenAKnownTestWithoutClassMayBelongToTheClass() {
        // the report of outerTest names no class, but the test case says it lives in the failed class: the class did run, so its failure must not land on innerTest
        registerClassifiedSolutionTests();
        var result = resultWithPassedTests("outerTest");

        addFeedbackOfClassLevelFailures(result, List.of(classLevelFailure(OUTER, "unrelated failure")), testIn("outerTest", null));

        assertThat(feedbackByTestName(result)).containsOnlyKeys("outerTest");
    }

    @Test
    void failureIsNotAClassErrorWhenAnUnknownTestWithoutClassWasReported() {
        // nothing says where this test belongs, so it may well be a test of the failed class
        registerClassifiedSolutionTests();
        var result = resultWithPassedTests();

        addFeedbackOfClassLevelFailures(result, List.of(classLevelFailure(OUTER, "unrelated failure")), testIn("unknownTest", null));

        assertThat(feedbackByTestName(result)).isEmpty();
    }

    @Test
    void failureIsNotAClassErrorWhenATestWithoutClassHasATestCaseWithoutClass() {
        registerSolutionTests(testIn("outerTest", OUTER), testIn("legacyTest", null));
        var result = resultWithPassedTests("legacyTest");

        addFeedbackOfClassLevelFailures(result, List.of(classLevelFailure(OUTER, "unrelated failure")), testIn("legacyTest", null));

        assertThat(feedbackByTestName(result)).containsOnlyKeys("legacyTest");
    }

    @Test
    void classLevelFailureIsStillShownWhenTheTestsWithoutClassAreKnownToBelongElsewhere() {
        registerClassifiedSolutionTests();
        var result = resultWithPassedTests("otherTest");

        addFeedbackOfClassLevelFailures(result, List.of(classLevelFailure(OUTER, "setup exploded")), testIn("otherTest", null));

        var feedback = feedbackByTestName(result);
        assertThat(feedback).containsOnlyKeys("outerTest", "innerTest", "otherTest");
        assertThat(feedback.get("outerTest").getMessageText()).contains("setup exploded");
        assertThat(feedback.get("innerTest").getMessageText()).contains("setup exploded");
    }

    @Test
    void classLevelFailureWithoutClassChangesNothing() {
        registerClassifiedSolutionTests();
        var result = resultWithPassedTests("otherTest");

        addFeedbackOfClassLevelFailures(result, List.of(classLevelFailure(null, "no class reported"), classLevelFailure(" ", "blank class")), testIn("otherTest", "de.tum.Other"));

        assertThat(feedbackByTestName(result)).containsOnlyKeys("otherTest");
    }

    @Test
    void classLevelFailureChangesNothingForTestCasesWithoutClass() {
        registerSolutionTests(testIn("outerTest", null), testIn("otherTest", null));
        var result = resultWithPassedTests("otherTest");

        addFeedbackOfClassLevelFailures(result, List.of(classLevelFailure(OUTER, "class unknown for the tests")), testIn("otherTest", null));

        assertThat(feedbackByTestName(result)).containsOnlyKeys("otherTest");
    }

    @Test
    void classLevelFailureOfUnrelatedClassChangesNothing() {
        registerClassifiedSolutionTests();
        var result = resultWithPassedTests("otherTest");

        addFeedbackOfClassLevelFailures(result, List.of(classLevelFailure("de.tum.Unrelated", "not a class of the exercise")), testIn("otherTest", "de.tum.Other"));

        assertThat(feedbackByTestName(result)).containsOnlyKeys("otherTest");
    }

    @Test
    void classLevelFailureOfAMultiTestClassUsesOneSharedMessage() {
        registerClassifiedSolutionTests();
        var result = new Result();

        addFeedbackOfClassLevelFailures(result, List.of(classLevelFailure(OUTER, "shared cause")));

        var feedback = feedbackByTestName(result);
        assertThat(feedback).containsOnlyKeys("outerTest", "innerTest");
        assertThat(feedback.get("outerTest").getMessage()).isSameAs(feedback.get("innerTest").getMessage());
    }

    @Test
    void errorInBeforeAllIsShownOnTheTestsWhenProcessingABuildResult() throws IOException {
        // A Gradle report for a class whose @BeforeAll failed: one made-up test for the class, no real test ever ran.
        registerClassifiedSolutionTests();
        String report = """
                <testsuite name="de.tum.Outer" tests="1" failures="1">
                    <testcase name="classMethod" classname="de.tum.Outer" time="0.001">
                        <failure message="java.lang.IllegalStateException: setup exploded" type="java.lang.IllegalStateException">stack trace</failure>
                    </testcase>
                </testsuite>
                """;
        List<LocalCITestJobDTO> failedTests = new ArrayList<>();
        List<LocalCITestJobDTO> successfulTests = new ArrayList<>();
        TestResultXmlParser.processTestResultFile(report, failedTests, successfulTests);
        var buildResult = new BuildResult("main", "assignment", "tests", false, null, List.of(new LocalCIJobDTO(failedTests, successfulTests)), List.of(), List.of(), false, 0);
        var participation = mock(ProgrammingExerciseParticipation.class);
        when(participation.getProgrammingExercise()).thenReturn(programmingExercise);

        Result result = localCIResultService.createResultFromBuildResult(buildResult, participation);

        var feedback = feedbackByTestName(result);
        assertThat(feedback).containsOnlyKeys("outerTest", "innerTest");
        assertThat(feedback.values()).allSatisfy(testFeedback -> {
            assertThat(testFeedback.isPositive()).isFalse();
            assertThat(testFeedback.getMessageText()).contains("setup exploded");
        });
    }

    @Test
    void skippedTestIsShownWithItsReasonWhenProcessingABuildResult() throws IOException {
        // A report where one test passed and another was skipped (e.g. @Disabled or a failed assumption), with the skip reason.
        // A skipped test of the same name as the passed one, listed first, must not make it a duplicate test case.
        registerClassifiedSolutionTests();
        String report = """
                <testsuite name="de.tum.Outer" tests="3" skipped="2">
                    <testcase name="outerTest" classname="de.tum.OuterCopy"><skipped/></testcase>
                    <testcase name="outerTest" classname="de.tum.Outer"/>
                    <testcase name="innerTest" classname="de.tum.Outer$Inner"><skipped message="Disabled until bug #42 is fixed"/></testcase>
                </testsuite>
                """;
        List<LocalCITestJobDTO> failedTests = new ArrayList<>();
        List<LocalCITestJobDTO> successfulTests = new ArrayList<>();
        List<LocalCITestJobDTO> skippedTests = new ArrayList<>();
        TestResultXmlParser.processTestResultFile(report, failedTests, successfulTests, skippedTests);
        var buildResult = new BuildResult("main", "assignment", "tests", false, null, List.of(new LocalCIJobDTO(failedTests, successfulTests, skippedTests)), List.of(), List.of(),
                false, 0);
        var participation = mock(ProgrammingExerciseParticipation.class);
        when(participation.getProgrammingExercise()).thenReturn(programmingExercise);

        Result result = localCIResultService.createResultFromBuildResult(buildResult, participation);

        assertThat(result.getTestCaseFeedbacks()).hasSize(2);
        var feedback = feedbackByTestName(result);
        assertThat(feedback).containsOnlyKeys("outerTest", "innerTest");
        assertThat(feedback.get("outerTest").isPositive()).isTrue();
        // The skipped test is neither passed nor failed, and keeps its reason instead of the generic "no result" message.
        assertThat(feedback.get("innerTest").isPositive()).isNull();
        assertThat(feedback.get("innerTest").getMessageText()).isEqualTo("This test was skipped, so it did not run. Reason: Disabled until bug #42 is fixed");
    }

    @Test
    void buildResultWithoutClassInformationIsProcessedAsBefore() throws IOException {
        // The same report without a classname (an older build agent, or a runner that does not report one): the error is still dropped.
        registerClassifiedSolutionTests();
        String report = """
                <testsuite name="de.tum.Outer" tests="1" failures="1">
                    <testcase name="classMethod"><failure message="setup exploded"/></testcase>
                </testsuite>
                """;
        List<LocalCITestJobDTO> failedTests = new ArrayList<>();
        List<LocalCITestJobDTO> successfulTests = new ArrayList<>();
        TestResultXmlParser.processTestResultFile(report, failedTests, successfulTests);
        var buildResult = new BuildResult("main", "assignment", "tests", false, null, List.of(new LocalCIJobDTO(failedTests, successfulTests)), List.of(), List.of(), false, 0);
        var participation = mock(ProgrammingExerciseParticipation.class);
        when(participation.getProgrammingExercise()).thenReturn(programmingExercise);

        Result result = localCIResultService.createResultFromBuildResult(buildResult, participation);

        assertThat(result.getTestCaseFeedbacks()).isEmpty();
    }

    @Test
    void shouldStoreTheClassOfNewTestCases() {
        registerClassifiedSolutionTests();

        var testCases = testCaseRepository.findByExerciseId(programmingExercise.getId());
        assertThat(testCases).extracting(ProgrammingExerciseTestCase::getTestName, ProgrammingExerciseTestCase::getTestClass).containsExactlyInAnyOrder(tuple("outerTest", OUTER),
                tuple("innerTest", INNER), tuple("siblingTest", "de.tum.OuterSibling"), tuple("otherTest", "de.tum.Other"));
    }

    @Test
    void shouldFillInAndUpdateTheClassOfExistingTestCasesWithoutMarkingTheTestCasesChanged() {
        registerSolutionTests(testIn("outerTest", null), testIn("innerTest", INNER), testIn("otherTest", null));
        var idsBefore = testCaseRepository.findByExerciseId(programmingExercise.getId()).stream()
                .collect(Collectors.toMap(ProgrammingExerciseTestCase::getTestName, ProgrammingExerciseTestCase::getId));

        // a later build reports the classes: a missing one is filled in, a moved test follows its new class, and a test without a reported class stays as it is
        boolean changed = feedbackCreationService
                .generateTestCasesFromBuildResult(solutionBuildOf(testIn("outerTest", OUTER), testIn("innerTest", "de.tum.Moved"), testIn("otherTest", null)), programmingExercise);

        assertThat(changed).isFalse();
        var testCases = testCaseRepository.findByExerciseId(programmingExercise.getId());
        assertThat(testCases).allSatisfy(testCase -> assertThat(testCase.getId()).isEqualTo(idsBefore.get(testCase.getTestName())));
        assertThat(testCases).extracting(ProgrammingExerciseTestCase::getTestName, ProgrammingExerciseTestCase::getTestClass).containsExactlyInAnyOrder(tuple("outerTest", OUTER),
                tuple("innerTest", "de.tum.Moved"), tuple("otherTest", null));
    }

    @Test
    void shouldKeepTheClassWhenABuildReportsTheSameNameFromTwoClasses() {
        registerSolutionTests(testIn("sharedName", OUTER));

        feedbackCreationService.generateTestCasesFromBuildResult(solutionBuildOf(testIn("sharedName", OUTER), testIn("sharedName", "de.tum.Other")), programmingExercise);

        assertThat(testCaseRepository.findByExerciseId(programmingExercise.getId())).extracting(ProgrammingExerciseTestCase::getTestClass).containsExactly(OUTER);
    }

    @Test
    void shouldStoreNoClassForANewTestNameThatTheFirstBuildReportsFromTwoClasses() {
        // the duplicate removal keeps one of the two new test cases, which must not keep the class it happened to be reported from
        registerSolutionTests(testIn("sharedName", OUTER), testIn("sharedName", "de.tum.Other"), testIn("uniqueName", INNER));

        var testCases = testCaseRepository.findByExerciseId(programmingExercise.getId());
        assertThat(testCases).extracting(ProgrammingExerciseTestCase::getTestName, ProgrammingExerciseTestCase::getTestClass).containsExactlyInAnyOrder(tuple("sharedName", null),
                tuple("uniqueName", INNER));
    }

    @Test
    void shouldStoreNoClassWhenEveryNewTestNameIsReportedFromTwoClasses() {
        registerSolutionTests(testIn("sharedName", OUTER), testIn("sharedName", "de.tum.Other"));

        assertThat(testCaseRepository.findByExerciseId(programmingExercise.getId())).extracting(ProgrammingExerciseTestCase::getTestName, ProgrammingExerciseTestCase::getTestClass)
                .containsExactly(tuple("sharedName", null));
    }

    @Test
    void shouldSetTheClassOfATestCaseThatBecomesActiveAgain() {
        registerSolutionTests(testIn("comesBack", null), testIn("stays", OUTER));
        var originalId = testCaseRepository.findByExerciseId(programmingExercise.getId()).stream().filter(testCase -> "comesBack".equals(testCase.getTestName())).findFirst()
                .orElseThrow().getId();
        feedbackCreationService.generateTestCasesFromBuildResult(solutionBuildOf(testIn("stays", OUTER)), programmingExercise);
        assertThat(testCaseRepository.findById(originalId).orElseThrow().isActive()).isFalse();

        feedbackCreationService.generateTestCasesFromBuildResult(solutionBuildOf(testIn("comesBack", INNER), testIn("stays", OUTER)), programmingExercise);

        var comesBack = testCaseRepository.findById(originalId).orElseThrow();
        assertThat(comesBack.isActive()).isTrue();
        assertThat(comesBack.getTestClass()).isEqualTo(INNER);
    }
}
