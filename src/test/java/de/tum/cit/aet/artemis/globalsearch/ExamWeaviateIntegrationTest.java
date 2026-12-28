package de.tum.cit.aet.artemis.globalsearch;

import static de.tum.cit.aet.artemis.globalsearch.util.WeaviateTestUtil.assertExamExistsInWeaviate;
import static de.tum.cit.aet.artemis.globalsearch.util.WeaviateTestUtil.assertExerciseExamDatesInWeaviate;
import static de.tum.cit.aet.artemis.globalsearch.util.WeaviateTestUtil.assertExerciseExistsInWeaviate;
import static de.tum.cit.aet.artemis.globalsearch.util.WeaviateTestUtil.awaitIndexing;
import static de.tum.cit.aet.artemis.globalsearch.util.WeaviateTestUtil.queryExamProperties;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.dto.ExamDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamUpdateDTO;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamFactory;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.globalsearch.config.schema.entityschemas.SearchableEntitySchema;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.ExamSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.ExerciseSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.service.SearchableEntityWeaviateService;
import de.tum.cit.aet.artemis.globalsearch.service.WeaviateService;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationLocalCILocalVCTest;

/**
 * Integration tests verifying that exam create and update operations correctly index exams in Weaviate.
 * <p>
 * Tests are skipped when Docker is not available or the Weaviate container failed to start.
 */
@EnabledIf("isWeaviateEnabled")
class ExamWeaviateIntegrationTest extends AbstractSpringIntegrationLocalCILocalVCTest {

    private static final String TEST_PREFIX = "examweaviateint";

    @Autowired
    private WeaviateService weaviateService;

    @Autowired
    private SearchableEntityWeaviateService searchableEntityWeaviateService;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private ExamTestRepository examRepository;

    private Course course;

    static boolean isWeaviateEnabled() {
        return weaviateContainer != null && weaviateContainer.isRunning();
    }

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 0, 1);
        course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateExam_indexesExamInWeaviate() throws Exception {
        Exam exam = ExamFactory.generateExam(course, "weaviate-create-test");
        exam.setTitle("Weaviate Create Test Exam");

        ExamDTO createdExam = request.postWithResponseBody("/api/exam/courses/" + course.getId() + "/exams", ExamUpdateDTO.of(exam), ExamDTO.class, HttpStatus.CREATED);

        assertThat(createdExam.id()).isPositive();
        assertExamExistsInWeaviate(weaviateService, createdExam.id());

        awaitIndexing(() -> {
            var properties = queryExamProperties(weaviateService, createdExam.id());
            assertThat(properties).isNotNull();
            assertThat(properties.get(SearchableEntitySchema.Properties.TITLE)).isEqualTo("Weaviate Create Test Exam");
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateExam_updatesExamInWeaviate() throws Exception {
        Exam exam = examUtilService.addExam(course);
        examUtilService.addExamChannel(exam, "weaviate-update-test");

        // Verify the exam is initially not in Weaviate (it was created via the util, not the API)
        // Now create it via API so it gets indexed
        Exam examForCreate = ExamFactory.generateExam(course, "weaviate-update-create");
        ExamDTO createdExam = request.postWithResponseBody("/api/exam/courses/" + course.getId() + "/exams", ExamUpdateDTO.of(examForCreate), ExamDTO.class, HttpStatus.CREATED);
        assertExamExistsInWeaviate(weaviateService, createdExam.id());

        // Update the exam title and dates
        examForCreate.setId(createdExam.id());
        examForCreate.setChannelName(createdExam.channelName());
        examForCreate.setTitle("Updated Weaviate Exam Title");
        ZonedDateTime newStartDate = examForCreate.getStartDate().plusHours(1);
        examForCreate.setStartDate(newStartDate);
        examForCreate.setEndDate(newStartDate.plusHours(2));
        examForCreate.setWorkingTime(examForCreate.getDuration());

        ExamDTO updatedExam = request.putWithResponseBody("/api/exam/courses/" + course.getId() + "/exams", ExamUpdateDTO.of(examForCreate), ExamDTO.class, HttpStatus.OK);

        awaitIndexing(() -> {
            var properties = queryExamProperties(weaviateService, updatedExam.id());
            assertThat(properties).isNotNull();
            assertThat(properties.get(SearchableEntitySchema.Properties.TITLE)).isEqualTo("Updated Weaviate Exam Title");
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateExamWorkingTime_updatesExamInWeaviate() throws Exception {
        // Create exam via API so it gets indexed
        Exam exam = ExamFactory.generateExam(course, "weaviate-wt-test");
        ExamDTO createdExam = request.postWithResponseBody("/api/exam/courses/" + course.getId() + "/exams", ExamUpdateDTO.of(exam), ExamDTO.class, HttpStatus.CREATED);
        assertExamExistsInWeaviate(weaviateService, createdExam.id());

        ZonedDateTime originalEndDate = createdExam.endDate();
        int workingTimeChange = 600; // extend by 10 minutes

        ExamDTO updatedExam = request.patchWithResponseBody("/api/exam/courses/" + course.getId() + "/exams/" + createdExam.id() + "/working-time", workingTimeChange,
                ExamDTO.class, HttpStatus.OK);

        assertThat(updatedExam.endDate()).isAfter(originalEndDate);

        awaitIndexing(() -> {
            var properties = queryExamProperties(weaviateService, updatedExam.id());
            assertThat(properties).isNotNull();
            assertThat(properties.get(SearchableEntitySchema.Properties.TITLE)).isEqualTo(createdExam.title());
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateExamWorkingTime_updatesExerciseExamDatesInWeaviate() throws Exception {
        // Create an exam with exercises via util and seed them in Weaviate
        Exam exam = examUtilService.addExamWithModellingAndTextAndFileUploadAndQuizAndEmptyGroup(course);
        examUtilService.addExamChannel(exam, "weaviate-wt-ex-test");
        searchableEntityWeaviateService.upsertExamAsync(ExamSearchableEntityDTO.fromExam(exam));
        searchableEntityWeaviateService.updateExercisesAsync(exam.getExerciseGroups().stream().flatMap(group -> group.getExercises().stream())
                .map(exercise -> ExerciseSearchableEntityDTO.fromExerciseWithExam(exercise, exam)).toList(), exam.getId());

        // Verify exercises are initially indexed with original exam dates
        awaitIndexing(() -> {
            for (ExerciseGroup group : exam.getExerciseGroups()) {
                for (Exercise exercise : group.getExercises()) {
                    assertExerciseExistsInWeaviate(weaviateService, exercise);
                    assertExerciseExamDatesInWeaviate(weaviateService, exercise.getId(), exam);
                }
            }
        });

        int workingTimeChange = 600; // extend by 10 minutes

        ExamDTO response = request.patchWithResponseBody("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/working-time", workingTimeChange, ExamDTO.class,
                HttpStatus.OK);
        Exam updatedExam = examRepository.findByIdElseThrow(response.id());

        // Verify exercises now reflect the updated exam end date
        awaitIndexing(() -> {
            for (ExerciseGroup group : exam.getExerciseGroups()) {
                for (Exercise exercise : group.getExercises()) {
                    assertExerciseExamDatesInWeaviate(weaviateService, exercise.getId(), updatedExam);
                }
            }
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateExamDates_updatesExerciseExamDatesInWeaviate() throws Exception {
        // Create an exam with exercises via util and seed them in Weaviate
        Exam exam = examUtilService.addExamWithModellingAndTextAndFileUploadAndQuizAndEmptyGroup(course);
        examUtilService.addExamChannel(exam, "weaviate-upd-ex-test");
        searchableEntityWeaviateService.upsertExamAsync(ExamSearchableEntityDTO.fromExam(exam));
        searchableEntityWeaviateService.updateExercisesAsync(exam.getExerciseGroups().stream().flatMap(group -> group.getExercises().stream())
                .map(exercise -> ExerciseSearchableEntityDTO.fromExerciseWithExam(exercise, exam)).toList(), exam.getId());

        awaitIndexing(() -> {
            for (ExerciseGroup group : exam.getExerciseGroups()) {
                for (Exercise exercise : group.getExercises()) {
                    assertExerciseExistsInWeaviate(weaviateService, exercise);
                }
            }
        });

        // Update exam dates via the update endpoint
        ZonedDateTime newStartDate = exam.getStartDate().plusHours(2);
        exam.setStartDate(newStartDate);
        exam.setEndDate(newStartDate.plusHours(3));
        exam.setWorkingTime(exam.getDuration());

        ExamDTO response = request.putWithResponseBody("/api/exam/courses/" + course.getId() + "/exams", ExamUpdateDTO.of(exam), ExamDTO.class, HttpStatus.OK);
        Exam updatedExam = examRepository.findByIdElseThrow(response.id());

        // Verify exercises now reflect the updated exam dates
        awaitIndexing(() -> {
            for (ExerciseGroup group : exam.getExerciseGroups()) {
                for (Exercise exercise : group.getExercises()) {
                    assertExerciseExamDatesInWeaviate(weaviateService, exercise.getId(), updatedExam);
                }
            }
        });
    }
}
