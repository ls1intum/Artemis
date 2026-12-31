package de.tum.cit.aet.artemis.exercise;

import static de.tum.cit.aet.artemis.core.util.QueryCountAssert.assertThatDb;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseDataRepository;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseConfigurationService;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.fileupload.util.FileUploadExerciseUtilService;
import de.tum.cit.aet.artemis.modeling.util.ModelingExerciseUtilService;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismDetectionConfig;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.dto.TextExerciseResponseDTO;
import de.tum.cit.aet.artemis.text.repository.TextExerciseRepository;
import de.tum.cit.aet.artemis.text.util.TextExerciseFactory;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

/**
 * Pins what reading an exercise costs, for the plagiarism detection configuration.
 * <p>
 * The configuration holds the key to its exercise and the exercise carries no mapped association to it, so loading an
 * exercise - of any type, on its own, through its course or through its exam - reads the exercise rows and nothing
 * else. Before the key moved, about twenty entity graphs and fetch joins pulled the table in for every exercise they
 * returned, whether or not the caller looked at it. The tests look at the statements themselves rather than at their
 * number: no read of an exercise may mention the table, and the flows that do report the configuration read it exactly
 * once, however many exercises they return.
 */
class ExercisePlagiarismDetectionConfigLoadProfileTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "plagconfigloadprofile";

    private static final Pattern PLAGIARISM_DETECTION_CONFIG_TABLE = Pattern.compile("\\bplagiarism_detection_config\\b");

    @Autowired
    private ExerciseDataRepository exerciseDataRepository;

    @Autowired
    private CourseTestRepository courseRepository;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository;

    @Autowired
    private ExerciseUtilService exerciseUtilService;

    @Autowired
    private ExerciseConfigurationService exerciseConfigurationService;

    @Autowired
    private TextExerciseRepository textExerciseRepository;

    @Autowired
    private ProgrammingExerciseTestRepository programmingExerciseRepository;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private ModelingExerciseUtilService modelingExerciseUtilService;

    @Autowired
    private FileUploadExerciseUtilService fileUploadExerciseUtilService;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    private long courseId;

    private long examId;

    private long textExerciseId;

    private long modelingExerciseId;

    private long fileUploadExerciseId;

    private long programmingExerciseId;

    private long examExerciseId;

    @BeforeEach
    void setup() {
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 1);
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        courseId = course.getId();

        textExerciseId = withConfig(textExerciseUtilService.createSampleTextExercise(course), 90).getId();
        modelingExerciseId = withConfig(modelingExerciseUtilService.addModelingExerciseToCourse(course), 80).getId();
        fileUploadExerciseId = withConfig(fileUploadExerciseUtilService.addFileUploadExercise(course, ZonedDateTime.now().minusDays(2), ZonedDateTime.now().minusDays(2),
                ZonedDateTime.now().plusDays(1), ZonedDateTime.now().plusDays(2)), 70).getId();
        programmingExerciseId = withConfig(programmingExerciseUtilService.addProgrammingExerciseToCourse(course), 60).getId();

        Exam exam = examUtilService.addExamWithExerciseGroup(courseRepository.findByIdElseThrow(courseId), true);
        examId = exam.getId();
        examExerciseId = exerciseUtilService.initializeConfigurations(exerciseRepository.save(TextExerciseFactory.generateTextExerciseForExam(exam.getExerciseGroups().getFirst())))
                .getId();
    }

    private void switchContinuousPlagiarismControl(long exerciseId, boolean enabled) {
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        exercise.setDueDate(ZonedDateTime.now().plusDays(5));
        exerciseRepository.save(exercise);
        PlagiarismDetectionConfig config = plagiarismDetectionConfigRepository.findByExerciseId(exerciseId).orElseThrow();
        config.setContinuousPlagiarismControlEnabled(enabled);
        plagiarismDetectionConfigRepository.save(config);
    }

    private <E extends Exercise> E withConfig(E exercise, int similarityThreshold) {
        PlagiarismDetectionConfig config = PlagiarismDetectionConfig.createDefault();
        config.setSimilarityThreshold(similarityThreshold);
        return exerciseUtilService.savePlagiarismDetectionConfig(exercise, config);
    }

    @Test
    void readingAnExerciseOfAnyTypeDoesNotReadItsPlagiarismDetectionConfig() throws Exception {
        for (long id : List.of(textExerciseId, modelingExerciseId, fileUploadExerciseId, programmingExerciseId)) {
            assertThat(readsTheTable(() -> exerciseRepository.findByIdElseThrow(id))).as("reading exercise " + id).isFalse();
        }
    }

    @Test
    void theFindersThatUsedToFetchTheConfigurationNoLongerReadIt() throws Exception {
        assertThat(readsTheTable(() -> programmingExerciseRepository.findForUpdateByIdElseThrow(programmingExerciseId))).isFalse();
        assertThat(readsTheTable(() -> programmingExerciseRepository.findByIdForImportElseThrow(programmingExerciseId))).isFalse();
        assertThat(readsTheTable(() -> programmingExerciseRepository.findByIdWithGradingCriteriaAndCategoriesElseThrow(programmingExerciseId))).isFalse();
        assertThat(readsTheTable(() -> exerciseDataRepository.findByIdElseThrow(textExerciseId))).isFalse();
        assertThat(readsTheTable(() -> textExerciseRepository.findForVersioningById(textExerciseId))).isFalse();
    }

    @Test
    void readingTheExercisesOfACourseDoesNotReadThePlagiarismDetectionConfig() throws Exception {
        assertThat(readsTheTable(() -> courseRepository.findWithEagerExercisesById(courseId))).isFalse();
        assertThat(readsTheTable(() -> courseRepository.findWithEagerExercisesAndExerciseDetailsAndLecturesById(courseId))).isFalse();
    }

    @Test
    void readingTheExercisesOfAnExamDoesNotReadThePlagiarismDetectionConfig() throws Exception {
        assertThat(readsTheTable(() -> examRepository.findWithExerciseGroupsAndExercisesById(examId))).isFalse();
        assertThat(readsTheTable(() -> examRepository.findAllExercisesWithDetailsByExamId(examId))).isFalse();
        assertThat(readsTheTable(() -> exerciseRepository.findByIdElseThrow(examExerciseId))).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void readingAnExerciseThroughTheApiReadsTheConfigurationOnlyWhenAskedFor() throws Exception {
        String url = "/api/text/text-exercises/" + textExerciseId;

        List<String> withoutTheFlag = statementsOf(() -> request.get(url, HttpStatus.OK, TextExerciseResponseDTO.class));
        assertThat(withoutTheFlag.stream().filter(sql -> PLAGIARISM_DETECTION_CONFIG_TABLE.matcher(sql).find())).as("reads of plagiarism_detection_config without the flag")
                .isEmpty();

        List<String> withTheFlag = statementsOf(() -> request.get(url + "?withPlagiarismDetectionConfig=true", HttpStatus.OK, TextExerciseResponseDTO.class));
        assertThat(withTheFlag.stream().filter(sql -> PLAGIARISM_DETECTION_CONFIG_TABLE.matcher(sql).find())).as("reads of plagiarism_detection_config with the flag").hasSize(1);

        // and what it read reaches the response, which is what the client shows
        TextExerciseResponseDTO exercise = request.get(url + "?withPlagiarismDetectionConfig=true", HttpStatus.OK, TextExerciseResponseDTO.class);
        assertThat(exercise.plagiarismDetectionConfig()).isNotNull();
        assertThat(exercise.plagiarismDetectionConfig().similarityThreshold()).isEqualTo(90);
    }

    @Test
    void loadingTheConfigurationsOfSeveralExercisesCostsOneQuery() throws Exception {
        List<Long> exerciseIds = List.of(textExerciseId, modelingExerciseId, fileUploadExerciseId, programmingExerciseId);

        var configurations = assertThatDb(() -> plagiarismDetectionConfigRepository.loadAllFor(exerciseIds)).hasBeenCalledTimes(1);

        assertThat(configurations).containsOnlyKeys(exerciseIds);
        assertThat(configurations.get(textExerciseId).similarityThreshold()).isEqualTo(90);
        assertThat(configurations.get(programmingExerciseId).similarityThreshold()).isEqualTo(60);
    }

    @Test
    void theSchedulerQueryFiltersOnTheConfigurationsWhichOneMoreQueryLoads() throws Exception {
        long secondTextExerciseId = withConfig(textExerciseUtilService.createSampleTextExercise(courseRepository.findByIdElseThrow(courseId)), 50).getId();
        // an exercise of another course, as another test class leaves behind in the shared database
        long foreignExerciseId = withConfig(textExerciseUtilService.createSampleTextExercise(courseUtilService.createCourse()), 40).getId();
        List<Long> switchedOn = List.of(textExerciseId, secondTextExerciseId, foreignExerciseId);
        switchedOn.forEach(exerciseId -> switchContinuousPlagiarismControl(exerciseId, true));

        try {
            var scheduled = exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue();

            // The query is not scoped to a course, so it returns the exercises of every test that switched the control on. Which
            // other exercises the shared database holds depends on the tests that ran before, so only this test's own can be asserted on.
            assertThat(scheduled).extracting(Exercise::getId).contains(foreignExerciseId);
            List<Long> ownExerciseIds = List.of(textExerciseId, secondTextExerciseId, modelingExerciseId, fileUploadExerciseId, programmingExerciseId, examExerciseId);
            // exactly the exercises whose configuration switches the control on are returned, although the query does not fetch it
            assertThat(scheduled).extracting(Exercise::getId).filteredOn(ownExerciseIds::contains).containsExactlyInAnyOrder(textExerciseId, secondTextExerciseId);

            List<Long> scheduledIds = scheduled.stream().map(Exercise::getId).toList();
            var configurations = assertThatDb(() -> plagiarismDetectionConfigRepository.loadAllFor(scheduledIds)).hasBeenCalledTimes(1);
            assertThat(configurations).containsOnlyKeys(scheduledIds);
            assertThat(configurations.values()).allSatisfy(configuration -> assertThat(configuration.continuousPlagiarismControlEnabled()).isTrue());
        }
        finally {
            // leave nothing behind that a query like the scheduler's would return to the tests that run after this one
            switchedOn.forEach(exerciseId -> switchContinuousPlagiarismControl(exerciseId, false));
        }
    }

    @Test
    void deletingTheExerciseDeletesItsConfiguration() {
        long configId = plagiarismDetectionConfigRepository.findByExerciseId(textExerciseId).orElseThrow().getId();

        // the configuration holds the key to its exercise, so the database removes it with the exercise
        exerciseRepository.deleteById(textExerciseId);

        assertThat(plagiarismDetectionConfigRepository.findById(configId)).isEmpty();
        assertThat(plagiarismDetectionConfigRepository.findByExerciseId(textExerciseId)).isEmpty();
    }

    @Test
    void updatingTheSettingsKeepsTheSameRow() {
        long idBefore = plagiarismDetectionConfigRepository.findByExerciseId(textExerciseId).orElseThrow().getId();

        var replacement = new PlagiarismDetectionConfigDTO(null, false, false, 7, 55, 0, 12);
        plagiarismDetectionConfigRepository.applyTo(textExerciseId, replacement);
        plagiarismDetectionConfigRepository.applyTo(textExerciseId, replacement);

        List<PlagiarismDetectionConfig> rows = plagiarismDetectionConfigRepository.findAllByExerciseIdIn(List.of(textExerciseId));
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().getId()).as("the permanent row is updated in place, never replaced").isEqualTo(idBefore);
        assertThat(rows.getFirst().getSimilarityThreshold()).isEqualTo(55);
        assertThat(rows.getFirst().getMinimumSize()).isEqualTo(12);
    }

    @Test
    void anUpdateThatCarriesNoConfigurationLeavesTheStoredOneAlone() {
        long idBefore = plagiarismDetectionConfigRepository.findByExerciseId(textExerciseId).orElseThrow().getId();

        plagiarismDetectionConfigRepository.applyTo(textExerciseId, null);

        var stored = plagiarismDetectionConfigRepository.findByExerciseId(textExerciseId).orElseThrow();
        assertThat(stored.getId()).isEqualTo(idBefore);
        assertThat(stored.getSimilarityThreshold()).isEqualTo(90);
    }

    @Test
    void insertingTheDefaultsAgainChangesNothing() {
        long idBefore = plagiarismDetectionConfigRepository.findByExerciseId(textExerciseId).orElseThrow().getId();

        exerciseConfigurationService.initialize(exerciseRepository.findByIdElseThrow(textExerciseId));
        exerciseConfigurationService.initialize(exerciseRepository.findByIdElseThrow(textExerciseId));

        List<PlagiarismDetectionConfig> rows = plagiarismDetectionConfigRepository.findAllByExerciseIdIn(List.of(textExerciseId));
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().getId()).isEqualTo(idBefore);
        assertThat(rows.getFirst().getSimilarityThreshold()).as("the stored settings are not reset by the idempotent insert").isEqualTo(90);
    }

    @Test
    void anExerciseStoredWithoutItsRowGetsTheDefaultsOnItsNextSaveAndKeepsTheRowAfterwards() {
        Exercise exercise = exerciseRepository.save(TextExerciseFactory.generateTextExerciseForExam(exerciseRepository.findByIdElseThrow(examExerciseId).getExerciseGroup()));
        assertThat(plagiarismDetectionConfigRepository.findByExerciseId(exercise.getId())).isEmpty();

        plagiarismDetectionConfigRepository.applyTo(exercise.getId(), null);

        var repaired = plagiarismDetectionConfigRepository.findByExerciseId(exercise.getId()).orElseThrow();
        assertThat(repaired.getSimilarityThreshold()).isEqualTo(90);

        plagiarismDetectionConfigRepository.applyTo(exercise.getId(), new PlagiarismDetectionConfigDTO(null, false, false, 7, 73, 0, 50));

        var updated = plagiarismDetectionConfigRepository.findByExerciseId(exercise.getId()).orElseThrow();
        assertThat(updated.getId()).as("the repaired row is updated in place, not replaced").isEqualTo(repaired.getId());
        assertThat(updated.getSimilarityThreshold()).isEqualTo(73);
    }

    @Test
    void initializingAnExerciseGivesItTheDefaultsExactlyOnceAndAppliesTheRequestedSettings() {
        Exercise exercise = exerciseRepository.save(TextExerciseFactory.generateTextExerciseForExam(exerciseRepository.findByIdElseThrow(examExerciseId).getExerciseGroup()));
        var requested = new PlagiarismDetectionConfigDTO(null, false, false, 7, 42, 0, 50);

        exerciseConfigurationService.initialize(exercise, new ExerciseSettingsDTO(null, requested, null));
        exerciseConfigurationService.initialize(exercise);

        List<PlagiarismDetectionConfig> rows = plagiarismDetectionConfigRepository.findAllByExerciseIdIn(List.of(exercise.getId()));
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().getSimilarityThreshold()).as("the second call keeps what the request asked for").isEqualTo(42);
    }

    @Test
    void loadingTheConfigurationOfOneExerciseReadsItInOneQuery() throws Exception {
        PlagiarismDetectionConfig stored = plagiarismDetectionConfigRepository.findByExerciseId(textExerciseId).orElseThrow();

        var configuration = assertThatDb(() -> plagiarismDetectionConfigRepository.loadFor(textExerciseId)).hasBeenCalledTimes(1);

        assertThat(stored.getExerciseId()).isEqualTo(textExerciseId);
        assertThat(configuration).isNotNull();
        assertThat(configuration.id()).isEqualTo(stored.getId());
        assertThat(configuration.similarityThreshold()).isEqualTo(90);
    }

    @Test
    void loadingTheConfigurationOfAnExerciseWithoutAStoredRowReturnsNone() {
        Exercise exercise = exerciseRepository.save(TextExerciseFactory.generateTextExerciseForExam(exerciseRepository.findByIdElseThrow(examExerciseId).getExerciseGroup()));
        assertThat(plagiarismDetectionConfigRepository.findByExerciseId(exercise.getId())).isEmpty();

        assertThat(plagiarismDetectionConfigRepository.loadFor(exercise.getId())).isNull();
    }

    @Test
    void aConfigurationWithoutAnExerciseCannotBeWritten() {
        PlagiarismDetectionConfig config = PlagiarismDetectionConfig.createDefault();
        assertThatThrownBy(() -> plagiarismDetectionConfigRepository.saveAndFlush(config)).as("a plagiarism detection configuration without an exercise").isNotNull();
    }

    @Test
    void anExerciseCannotHaveTwoConfigurations() {
        Exercise exercise = exerciseRepository.findByIdElseThrow(textExerciseId);
        PlagiarismDetectionConfig second = PlagiarismDetectionConfig.createDefault();
        second.setExercise(exercise);

        assertThatThrownBy(() -> plagiarismDetectionConfigRepository.saveAndFlush(second)).as("a second configuration for the same exercise").isNotNull();
    }

    @Test
    void eachExerciseHasItsOwnConfigurationMatchedThroughTheKeyOnTheConfiguration() {
        assertThat(plagiarismDetectionConfigRepository.findAllByExerciseIdIn(List.of(textExerciseId, modelingExerciseId, fileUploadExerciseId, programmingExerciseId))).hasSize(4)
                .extracting(PlagiarismDetectionConfig::getExerciseId).containsExactlyInAnyOrder(textExerciseId, modelingExerciseId, fileUploadExerciseId, programmingExerciseId);
    }

    private boolean readsTheTable(ThrowingCall call) throws Exception {
        return statementsOf(call).stream().anyMatch(sql -> PLAGIARISM_DETECTION_CONFIG_TABLE.matcher(sql).find());
    }

    private List<String> statementsOf(ThrowingCall call) throws Exception {
        queryInterceptor.startQueryCount();
        call.run();
        return queryInterceptor.getStatements();
    }

    @FunctionalInterface
    private interface ThrowingCall {

        void run() throws Exception;
    }
}
