package de.tum.cit.aet.artemis.athena.service.connectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.athena.AbstractAthenaTest;
import de.tum.cit.aet.artemis.athena.service.AthenaSubmissionSelectionService;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.repository.TextExerciseRepository;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class AthenaSubmissionSelectionServiceTest extends AbstractAthenaTest {

    private static final String TEST_PREFIX = "athenasubmissionselectionservicetest";

    private static final CourseAthenaConfigDTO GRADING_FEEDBACK_ENABLED = new CourseAthenaConfigDTO(true, false, 0, 0);

    @Autowired
    private AthenaSubmissionSelectionService athenaSubmissionSelectionService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private TextExerciseRepository textExerciseRepository;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private ProgrammingExerciseTestRepository programmingExerciseRepository;

    private TextExercise textExercise;

    private TextSubmission textSubmission1;

    private TextSubmission textSubmission2;

    private ProgrammingExercise programmingExercise;

    private ProgrammingSubmission programmingSubmission1;

    private ProgrammingSubmission programmingSubmission2;

    @BeforeEach
    void setUp() {
        athenaRequestMockProvider.enableMockingOfRequests();

        var course = courseUtilService.createCourse();

        textExercise = textExerciseUtilService.createSampleTextExercise(course);
        textExercise.setGradingCriteria(Set.of(new GradingCriterion()));
        textExerciseRepository.save(textExercise);
        textSubmission1 = new TextSubmission(1L);
        textSubmission2 = new TextSubmission(2L);

        programmingExercise = programmingExerciseUtilService.createSampleProgrammingExercise(course);
        programmingExercise.setGradingCriteria(Set.of(new GradingCriterion()));
        // Athena grading feedback is only offered for manually assessed programming exercises; automatically
        // assessed ones rely on unit-test feedback.
        programmingExercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        programmingExerciseRepository.save(programmingExercise);
        programmingSubmission1 = new ProgrammingSubmission();
        programmingSubmission1.setId(3L);
        programmingSubmission2 = new ProgrammingSubmission();
        programmingSubmission2.setId(4L);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTextSubmissionSelectionFromEmpty() {
        var submission = athenaSubmissionSelectionService.getProposedSubmissionId(textExercise, GRADING_FEEDBACK_ENABLED, List.of());
        assertThat(submission).isEmpty();
        athenaRequestMockProvider.verify(); // Ensure that there was no request
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testProgrammingSubmissionSelectionFromEmpty() {
        var submission = athenaSubmissionSelectionService.getProposedSubmissionId(programmingExercise, GRADING_FEEDBACK_ENABLED, List.of());
        assertThat(submission).isEmpty();
        athenaRequestMockProvider.verify(); // Ensure that there was no request
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSubmissionSelectionFromOneText() {
        athenaRequestMockProvider.mockSelectSubmissionsAndExpect("text", 1, jsonPath("$.exercise.id").value(textExercise.getId()), jsonPath("$.submissionIds").isArray());
        var submission = athenaSubmissionSelectionService.getProposedSubmissionId(textExercise, GRADING_FEEDBACK_ENABLED, List.of(textSubmission1.getId()));
        assertThat(submission).contains(textSubmission1.getId());
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSubmissionSelectionFromOneProgramming() {
        athenaRequestMockProvider.mockSelectSubmissionsAndExpect("programming", 3, jsonPath("$.exercise.id").value(programmingExercise.getId()),
                jsonPath("$.submissionIds").isArray());
        var submission = athenaSubmissionSelectionService.getProposedSubmissionId(programmingExercise, GRADING_FEEDBACK_ENABLED, List.of(programmingSubmission1.getId()));
        assertThat(submission).contains(programmingSubmission1.getId());
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTextNoSubmissionSelectionFromOne() {
        athenaRequestMockProvider.mockSelectSubmissionsAndExpect("text", -1, jsonPath("$.exercise.id").value(textExercise.getId()), jsonPath("$.submissionIds").isArray());
        var submission = athenaSubmissionSelectionService.getProposedSubmissionId(textExercise, GRADING_FEEDBACK_ENABLED, List.of(textSubmission1.getId()));
        assertThat(submission).isEmpty();
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testProgrammingNoSubmissionSelectionFromOne() {
        athenaRequestMockProvider.mockSelectSubmissionsAndExpect("programming", -1, jsonPath("$.exercise.id").value(programmingExercise.getId()),
                jsonPath("$.submissionIds").isArray());
        var submission = athenaSubmissionSelectionService.getProposedSubmissionId(programmingExercise, GRADING_FEEDBACK_ENABLED, List.of(programmingSubmission1.getId()));
        assertThat(submission).isEmpty();
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSubmissionSelectionFromTwoText() {
        athenaRequestMockProvider.mockSelectSubmissionsAndExpect("text", 1, jsonPath("$.exercise.id").value(textExercise.getId()), jsonPath("$.submissionIds").isArray());
        var submission = athenaSubmissionSelectionService.getProposedSubmissionId(textExercise, GRADING_FEEDBACK_ENABLED,
                List.of(textSubmission1.getId(), textSubmission2.getId()));
        assertThat(submission).contains(textSubmission1.getId());
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSubmissionSelectionFromTwoProgramming() {
        athenaRequestMockProvider.mockSelectSubmissionsAndExpect("programming", 4, jsonPath("$.exercise.id").value(programmingExercise.getId()),
                jsonPath("$.submissionIds").isArray());
        var submission = athenaSubmissionSelectionService.getProposedSubmissionId(programmingExercise, GRADING_FEEDBACK_ENABLED,
                List.of(programmingSubmission1.getId(), programmingSubmission2.getId()));
        assertThat(submission).contains(programmingSubmission2.getId());
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTextSubmissionSelectionWithFeedbackSuggestionsDisabled() {
        assertThatThrownBy(() -> athenaSubmissionSelectionService.getProposedSubmissionId(textExercise, CourseAthenaConfigDTO.DISABLED, List.of(textSubmission1.getId())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testProgrammingSubmissionSelectionWithFeedbackSuggestionsDisabled() {
        assertThatThrownBy(
                () -> athenaSubmissionSelectionService.getProposedSubmissionId(programmingExercise, CourseAthenaConfigDTO.DISABLED, List.of(programmingSubmission1.getId())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTextSubmissionSelectionWithException() {
        athenaRequestMockProvider.mockGetSelectedSubmissionAndExpectNetworkingException("text");
        assertThatNoException()
                .isThrownBy(() -> athenaSubmissionSelectionService.getProposedSubmissionId(textExercise, GRADING_FEEDBACK_ENABLED, List.of(textSubmission1.getId())));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testProgrammingSubmissionSelectionWithException() {
        athenaRequestMockProvider.mockGetSelectedSubmissionAndExpectNetworkingException("programming");
        assertThatNoException()
                .isThrownBy(() -> athenaSubmissionSelectionService.getProposedSubmissionId(programmingExercise, GRADING_FEEDBACK_ENABLED, List.of(programmingSubmission1.getId())));
    }
}
