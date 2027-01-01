package de.tum.cit.aet.artemis.athena.service.connectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;

import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.web.client.RequestMatcher;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.athena.AbstractAthenaTest;
import de.tum.cit.aet.artemis.athena.dto.AthenaExerciseDTO;
import de.tum.cit.aet.artemis.athena.service.AthenaDTOConverterService;
import de.tum.cit.aet.artemis.athena.service.AthenaModuleService;
import de.tum.cit.aet.artemis.athena.service.AthenaSubmissionSendingService;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class AthenaSubmissionSendingServiceTest extends AbstractAthenaTest {

    private static final String TEST_PREFIX = "athenasubmissionsendingservice";

    private static final CourseAthenaConfigDTO GRADING_FEEDBACK_ENABLED = new CourseAthenaConfigDTO(true, false, 0, 0);

    private static final int MAX_SUBMISSIONS_PER_REQUEST = 100;

    private static final Language DEFAULT_SUBMISSION_LANGUAGE = Language.ENGLISH;

    private static final String DEFAULT_SUBMISSION_TEXT = "This is a test submission.";

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @Autowired
    private AthenaModuleService athenaModuleService;

    @Autowired
    private AthenaDTOConverterService athenaDTOConverterService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepository;

    @Autowired
    private UserUtilService userUtilService;

    private AthenaSubmissionSendingService athenaSubmissionSendingService;

    private User student;

    private User secondStudent;

    private TextExercise textExercise;

    private ProgrammingExercise programmingExercise;

    @BeforeEach
    void setUp() {
        athenaRequestMockProvider.enableMockingOfRequests();
        List<User> students = userUtilService.addUsers(TEST_PREFIX, 2, 0, 0, 0);
        student = students.getFirst();
        secondStudent = students.get(1);

        athenaSubmissionSendingService = createService(submissionRepository);

        var course = courseUtilService.createCourse();

        textExercise = textExerciseUtilService.createSampleTextExercise(course);

        programmingExercise = programmingExerciseUtilService.createSampleProgrammingExercise(course);
        // Athena grading feedback is only offered for manually assessed programming exercises; automatically
        // assessed ones rely on unit-test feedback.
        programmingExercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
    }

    private AthenaSubmissionSendingService createService(SubmissionRepository submissions) {
        return new AthenaSubmissionSendingService(athenaRequestMockProvider.getRestClient(), submissions, athenaModuleService, athenaDTOConverterService);
    }

    private TextSubmission newTextSubmission(StudentParticipation participation) {
        var submission = new TextSubmission();
        submission.setLanguage(DEFAULT_SUBMISSION_LANGUAGE);
        submission.setText(DEFAULT_SUBMISSION_TEXT);
        submission.setSubmitted(true);
        submission.setSubmissionDate(participation.getInitializationDate());
        submission.setParticipation(participation);
        return submission;
    }

    private Submission saveTextSubmission(User participant) {
        var participation = studentParticipationRepository.save(ParticipationFactory.generateStudentParticipation(InitializationState.FINISHED, textExercise, participant));
        return submissionRepository.save(newTextSubmission(participation));
    }

    @Test
    void testSendTextSubmissionsSuccess() {
        saveTextSubmission(student);
        athenaRequestMockProvider.mockSendSubmissionsAndExpect("text", jsonPath("$.exercise.id").value(textExercise.getId()),
                jsonPath("$.exercise.title").value(textExercise.getTitle()), jsonPath("$.exercise.maxPoints").value(textExercise.getMaxPoints()),
                jsonPath("$.exercise.bonusPoints").value(textExercise.getBonusPoints()), jsonPath("$.exercise.gradingInstructions").value(textExercise.getGradingInstructions()),
                jsonPath("$.exercise.problemStatement").value(textExercise.getProblemStatement()), jsonPath("$.submissions[0].exerciseId").value(textExercise.getId()),
                jsonPath("$.submissions[0].text").value(DEFAULT_SUBMISSION_TEXT), jsonPath("$.submissions[0].language").value(DEFAULT_SUBMISSION_LANGUAGE.toString()));

        athenaSubmissionSendingService.sendSubmissions(AthenaExerciseDTO.of(textExercise), GRADING_FEEDBACK_ENABLED);
        athenaRequestMockProvider.verify();
    }

    private void createProgrammingSubmissionForSubmissionSending() {
        var studentParticipation = ParticipationFactory.generateStudentParticipation(InitializationState.FINISHED, programmingExercise, student);
        studentParticipationRepository.save(studentParticipation);
        var submission = ParticipationFactory.generateProgrammingSubmission(true);
        submission.setParticipation(studentParticipation);
        submissionRepository.save(submission);
    }

    @Test
    void testSendSubmissionsSuccessProgramming() {
        createProgrammingSubmissionForSubmissionSending();
        athenaRequestMockProvider.mockSendSubmissionsAndExpect("programming", jsonPath("$.exercise.id").value(programmingExercise.getId()),
                jsonPath("$.exercise.title").value(programmingExercise.getTitle()), jsonPath("$.exercise.maxPoints").value(programmingExercise.getMaxPoints()),
                jsonPath("$.exercise.bonusPoints").value(programmingExercise.getBonusPoints()),
                jsonPath("$.exercise.gradingInstructions").value(programmingExercise.getGradingInstructions()),
                jsonPath("$.exercise.problemStatement").value(programmingExercise.getProblemStatement()),
                jsonPath("$.submissions[0].exerciseId").value(programmingExercise.getId()), jsonPath("$.submissions[0].repositoryUri").isString());

        athenaSubmissionSendingService.sendSubmissions(AthenaExerciseDTO.of(programmingExercise), GRADING_FEEDBACK_ENABLED);
        athenaRequestMockProvider.verify();
    }

    @Test
    void testSendNoSubmissions() {
        athenaSubmissionSendingService.sendSubmissions(AthenaExerciseDTO.of(textExercise), GRADING_FEEDBACK_ENABLED);
        athenaSubmissionSendingService.sendSubmissions(AthenaExerciseDTO.of(programmingExercise), GRADING_FEEDBACK_ENABLED);
        athenaRequestMockProvider.verify(); // Ensure that there was no request
    }

    @Test
    void testSendMultipleSubmissionBatches() {
        var participation = ParticipationFactory.generateStudentParticipation(InitializationState.FINISHED, textExercise, student);
        List<Submission> submissions = LongStream.rangeClosed(1, MAX_SUBMISSIONS_PER_REQUEST + 1).mapToObj(id -> {
            Submission submission = newTextSubmission(participation);
            submission.setId(id);
            return submission;
        }).toList();
        var pagedSubmissions = mock(SubmissionRepository.class);
        when(pagedSubmissions.findLatestSubmittedSubmissionsByExerciseId(eq(textExercise.getId()), any())).thenAnswer(invocation -> {
            Pageable page = invocation.getArgument(1);
            return new PageImpl<>(submissions.stream().skip(page.getOffset()).limit(page.getPageSize()).toList(), page, submissions.size());
        });
        athenaRequestMockProvider.mockSendSubmissionsAndExpect("text", sendsSubmissions(1, MAX_SUBMISSIONS_PER_REQUEST));
        athenaRequestMockProvider.mockSendSubmissionsAndExpect("text", sendsSubmissions(MAX_SUBMISSIONS_PER_REQUEST + 1, MAX_SUBMISSIONS_PER_REQUEST + 1));

        createService(pagedSubmissions).sendSubmissions(AthenaExerciseDTO.of(textExercise), GRADING_FEEDBACK_ENABLED);

        athenaRequestMockProvider.verify();
    }

    @Test
    void testPagesOfLatestSubmissionsAreComplete() {
        Submission first = saveTextSubmission(student);
        Submission second = saveTextSubmission(secondStudent);

        var firstPage = submissionRepository.findLatestSubmittedSubmissionsByExerciseId(textExercise.getId(), PageRequest.of(0, 1));
        var secondPage = submissionRepository.findLatestSubmittedSubmissionsByExerciseId(textExercise.getId(), PageRequest.of(1, 1));

        assertThat(firstPage.getTotalElements()).isEqualTo(2);
        assertThat(Stream.concat(firstPage.stream(), secondPage.stream())).extracting(Submission::getId).containsExactlyInAnyOrder(first.getId(), second.getId());
    }

    private static RequestMatcher sendsSubmissions(int firstId, int lastId) {
        return jsonPath("$.submissions[*].id", containsInAnyOrder(IntStream.rangeClosed(firstId, lastId).boxed().toArray()));
    }

    @Test
    void testSendSubmissionsWithFeedbackSuggestionsDisabledText() {
        assertThatThrownBy(() -> athenaSubmissionSendingService.sendSubmissions(AthenaExerciseDTO.of(textExercise), CourseAthenaConfigDTO.DISABLED))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
