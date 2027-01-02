package de.tum.cit.aet.artemis.text;

import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.userTopic;
import static java.time.ZonedDateTime.now;
import static java.time.temporal.ChronoUnit.MILLIS;
import static java.util.Arrays.asList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.isA;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.notNull;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.assertj.core.data.Offset;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Complaint;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintResponse;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackSeverity;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.GradingInstruction;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.ComplaintDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackDTO;
import de.tum.cit.aet.artemis.assessment.dto.ResultDTO;
import de.tum.cit.aet.artemis.assessment.repository.LongFeedbackTextRepository;
import de.tum.cit.aet.artemis.assessment.repository.TextBlockRepository;
import de.tum.cit.aet.artemis.assessment.service.AssessmentUpdate;
import de.tum.cit.aet.artemis.assessment.test_repository.ComplaintTestRepository;
import de.tum.cit.aet.artemis.assessment.test_repository.ExampleParticipationTestRepository;
import de.tum.cit.aet.artemis.assessment.util.ComplaintUtilService;
import de.tum.cit.aet.artemis.core.connector.AthenaRequestMockProvider;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseAthenaConfig;
import de.tum.cit.aet.artemis.course.dto.CourseAssessmentDashboardDTO;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.dto.ExamWithExerciseGroupsDTO;
import de.tum.cit.aet.artemis.exam.repository.ExerciseGroupRepository;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.fileupload.util.FileUploadExerciseFactory;
import de.tum.cit.aet.artemis.fileupload.util.FileUploadExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;
import de.tum.cit.aet.artemis.text.domain.TextBlock;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.dto.ComplaintResponseRequestDTO;
import de.tum.cit.aet.artemis.text.dto.TextAssessmentDTO;
import de.tum.cit.aet.artemis.text.dto.TextAssessmentUpdateDTO;
import de.tum.cit.aet.artemis.text.dto.TextBlockDTO;
import de.tum.cit.aet.artemis.text.dto.TextExampleResultDTO;
import de.tum.cit.aet.artemis.text.dto.TextParticipationDTO;
import de.tum.cit.aet.artemis.text.dto.TextSubmissionAssessmentDTO;
import de.tum.cit.aet.artemis.text.dto.TextSubmissionResponseDTO;
import de.tum.cit.aet.artemis.text.dto.TextSubmissionWithoutAssessmentDTO;
import de.tum.cit.aet.artemis.text.repository.TextExerciseRepository;
import de.tum.cit.aet.artemis.text.service.TextAssessmentService;
import de.tum.cit.aet.artemis.text.test_repository.TextSubmissionTestRepository;
import de.tum.cit.aet.artemis.text.util.TextExerciseFactory;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class TextAssessmentIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "textassessment";

    @Autowired
    private ComplaintTestRepository complaintRepo;

    @Autowired
    private TextBlockRepository textBlockRepository;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private TextExerciseRepository textExerciseRepository;

    @Autowired
    private TextSubmissionTestRepository textSubmissionRepository;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @Autowired
    private ExampleParticipationTestRepository exampleParticipationRepository;

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepository;

    @Autowired
    private ExerciseGroupRepository exerciseGroupRepository;

    @Autowired
    private ExamTestRepository examTestRepository;

    @Autowired
    private TextAssessmentService textAssessmentService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private FileUploadExerciseUtilService fileUploadExerciseUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private ComplaintUtilService complaintUtilService;

    private TextExercise textExercise;

    private Course course;

    @Autowired
    protected AthenaRequestMockProvider athenaRequestMockProvider;

    @Autowired
    private LongFeedbackTextRepository longFeedbackTextRepository;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 5, 3, 0, 1);
        course = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("Text", TEST_PREFIX);
        textExercise = ExerciseUtilService.findTextExerciseWithTitle(course.getExercises(), "Text");
        textExercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        exerciseRepository.save(textExercise);
        // every test indirectly uses the submission selection in Athena, so we mock it here
        athenaRequestMockProvider.enableMockingOfRequests();
        athenaRequestMockProvider.mockSelectSubmissionsAndExpect("text", 0); // always select the first submission
    }

    @AfterEach
    void tearDown() throws Exception {
        athenaRequestMockProvider.reset();
    }

    @ParameterizedTest
    @CsvSource({ "save,false", "save,true", "submit,false", "submit,true", "after-complaint,false", "after-complaint,true", "cancel,false", "cancel,true" })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void assessmentMutationsAuthorizeBeforeRevealingParticipationBinding(String operation, boolean foreignCourse) throws Exception {
        var submission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise,
                ParticipationFactory.generateTextSubmission("Original submitted text", Language.ENGLISH, true), TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        var result = submission.getLatestResult();
        var originalFeedback = new Feedback().credits(2.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("Original feedback");
        participationUtilService.addFeedbackToResult(originalFeedback, result);
        var originalResult = resultRepository.findByIdElseThrow(result.getId());
        var originalScore = originalResult.getScore();
        var originalCompletionDate = originalResult.getCompletionDate();
        long resultCount = resultRepository.count();
        long submissionCount = submissionRepository.count();
        var caller = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        userUtilService.unenrollUserFromCourse(caller, course);
        userUtilService.enrollUserInCourse(caller, foreignCourse ? courseUtilService.addEmptyCourse() : course, foreignCourse ? CourseRole.INSTRUCTOR : CourseRole.STUDENT);

        for (long participationId : List.of(submission.getParticipation().getId(), Long.MAX_VALUE)) {
            switch (operation) {
                case "save", "submit" -> saveOrSubmitTextAssessment(participationId, result.getId(), new TextAssessmentDTO(List.of(), Set.of(), "Unauthorized note"),
                        operation.equals("submit"), HttpStatus.FORBIDDEN);
                case "after-complaint" -> request.put("/api/text/participations/" + participationId + "/submissions/" + submission.getId() + "/text-assessment-after-complaint",
                        new TextAssessmentUpdateDTO(List.of(), null, "Unauthorized note", Set.of()), HttpStatus.FORBIDDEN);
                case "cancel" -> request.postWithoutResponseBody("/api/text/participations/" + participationId + "/submissions/" + submission.getId() + "/cancel-assessment", null,
                        HttpStatus.FORBIDDEN);
                default -> throw new IllegalArgumentException(operation);
            }
        }

        var storedResult = resultRepository.findByIdWithEagerFeedbacksElseThrow(result.getId());
        assertThat(storedResult.getScore()).isEqualTo(originalScore);
        assertThat(storedResult.getCompletionDate().toInstant()).isEqualTo(originalCompletionDate.toInstant());
        assertThat(storedResult.getAssessor().getId()).isEqualTo(caller.getId());
        assertThat(storedResult.getFeedbacks()).singleElement().satisfies(feedback -> {
            assertThat(feedback.getId()).isEqualTo(originalFeedback.getId());
            assertThat(feedback.getCredits()).isEqualTo(2.0);
            assertThat(feedback.getDetailText()).isEqualTo("Original feedback");
        });
        var storedSubmission = (TextSubmission) submissionRepository.findByIdWithResultsElseThrow(submission.getId());
        assertThat(storedSubmission.getParticipation().getId()).isEqualTo(submission.getParticipation().getId());
        assertThat(storedSubmission.getText()).isEqualTo("Original submitted text");
        assertThat(storedSubmission.getResults()).extracting(Result::getId).containsExactly(result.getId());
        assertThat(resultRepository.count()).isEqualTo(resultCount);
        assertThat(submissionRepository.count()).isEqualTo(submissionCount);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void submitAssessmentAuthorizesBeforeRevealingExerciseType(boolean foreignCourse) throws Exception {
        var exercise = FileUploadExerciseFactory.generateFileUploadExercise(now().minusDays(2), now().minusDays(1), now().plusDays(1), "png,pdf", course);
        exercise = exerciseRepository.save(exercise);
        var submission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessor(exercise, ParticipationFactory.generateFileUploadSubmission(true),
                TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        var result = submission.getLatestResult();
        var caller = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        userUtilService.unenrollUserFromCourse(caller, course);
        userUtilService.enrollUserInCourse(caller, foreignCourse ? courseUtilService.addEmptyCourse() : course, foreignCourse ? CourseRole.INSTRUCTOR : CourseRole.STUDENT);

        saveOrSubmitTextAssessment(submission.getParticipation().getId(), result.getId(), new TextAssessmentDTO(List.of(), Set.of(), "Unauthorized note"), true,
                HttpStatus.FORBIDDEN);

        var storedSubmission = submissionRepository.findByIdWithResultsElseThrow(submission.getId());
        assertThat(storedSubmission).isInstanceOf(FileUploadSubmission.class);
        assertThat(storedSubmission.getResults()).extracting(Result::getId).containsExactly(result.getId());
        assertThat(resultRepository.findByIdElseThrow(result.getId()).getAssessor().getId()).isEqualTo(caller.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void saveAssessmentRejectsMissingGradingInstruction(boolean submit) throws Exception {
        var submission = ParticipationFactory.generateTextSubmission("Some submitted text", Language.ENGLISH, true);
        submission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, submission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        var result = submission.getLatestResult();
        var originalFeedback = new Feedback().credits(2.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("original assessment");
        participationUtilService.addFeedbackToResult(originalFeedback, result);
        var instruction = new GradingInstruction();
        instruction.setId(Long.MAX_VALUE);
        var feedback = new Feedback().credits(1.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("invalid instruction");
        feedback.setGradingInstruction(instruction);

        saveOrSubmitTextAssessment(submission.getParticipation().getId(), result.getId(), new TextAssessmentDTO(List.of(FeedbackDTO.of(feedback)), null, null), submit,
                HttpStatus.BAD_REQUEST);

        assertThat(resultRepository.findByIdWithEagerFeedbacksElseThrow(result.getId()).getFeedbacks()).singleElement()
                .satisfies(item -> assertThat(item.getId()).isEqualTo(originalFeedback.getId()));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void saveAssessmentRejectsTooLongReference(boolean submit) throws Exception {
        TextSubmission submission = ParticipationFactory.generateTextSubmission("Some submitted text", Language.ENGLISH, true);
        submission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, submission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        Result result = submission.getLatestResult();
        Feedback feedback = new Feedback().credits(1.0).type(FeedbackType.MANUAL).detailText("Good point").reference("a".repeat(Feedback.MAX_REFERENCE_LENGTH + 1));

        saveOrSubmitTextAssessment(submission.getParticipation().getId(), result.getId(), new TextAssessmentDTO(List.of(FeedbackDTO.of(feedback)), null, null), submit,
                HttpStatus.BAD_REQUEST);

        assertThat(resultRepository.findByIdWithEagerFeedbacksElseThrow(result.getId()).getFeedbacks()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(FeedbackSeverity.class)
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void saveAssessmentPreservesFeedbackSeverity(FeedbackSeverity severity) throws Exception {
        TextSubmission submission = ParticipationFactory.generateTextSubmission("Some submitted text", Language.ENGLISH, true);
        submission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, submission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        Result result = submission.getLatestResult();
        Feedback feedback = new Feedback().credits(1.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("Review hint");
        feedback.setSeverity(severity);
        TextAssessmentDTO body = new TextAssessmentDTO(List.of(FeedbackDTO.of(feedback)), null, null);

        ResultDTO saved = saveOrSubmitTextAssessment(submission.getParticipation().getId(), result.getId(), body, false, HttpStatus.OK);

        assertThat(saved.feedbacks()).singleElement().satisfies(item -> assertThat(item.severity()).isEqualTo(severity));
        assertThat(resultRepository.findByIdWithEagerFeedbacksElseThrow(result.getId()).getFeedbacks()).singleElement()
                .satisfies(item -> assertThat(item.getSeverity()).isEqualTo(severity));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void saveAssessmentMovesFeedbackToAnotherTextBlock() throws Exception {
        TextSubmission submission = ParticipationFactory.generateTextSubmission("This is Part 1, and this is Part 2.", Language.ENGLISH, true);
        submission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, submission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        TextBlock first = new TextBlock().startIndex(0).endIndex(15).automatic();
        TextBlock second = new TextBlock().startIndex(16).endIndex(35).automatic();
        textExerciseUtilService.addAndSaveTextBlocksToTextSubmission(Set.of(first, second), submission);
        TextBlock added = new TextBlock().startIndex(20).endIndex(35).text("this is Part 2.");
        added.setSubmission(submission);
        added.computeId();
        long participationId = submission.getParticipation().getId();
        long resultId = submission.getLatestResult().getId();

        Feedback feedback = new Feedback().credits(1.0).type(FeedbackType.MANUAL).detailText("Good point").reference(first.getId());
        ResultDTO saved = saveOrSubmitTextAssessment(participationId, resultId, new TextAssessmentDTO(List.of(FeedbackDTO.of(feedback)), null, null), false, HttpStatus.OK);
        feedback.setId(saved.feedbacks().getFirst().id());

        // both directions between two stored blocks, because the order in which they are updated must not matter
        for (TextBlock target : List.of(first, second, first, added)) {
            feedback.setReference(target.getId());
            saveOrSubmitTextAssessment(participationId, resultId, new TextAssessmentDTO(List.of(FeedbackDTO.of(feedback)), Set.of(TextBlockDTO.of(target)), null), false,
                    HttpStatus.OK);

            assertThat(textBlockRepository.findAllBySubmissionId(submission.getId())).filteredOn(block -> block.getFeedback() != null).singleElement().satisfies(block -> {
                assertThat(block.getId()).isEqualTo(target.getId());
                assertThat(block.getFeedback().getId()).isEqualTo(feedback.getId());
            });
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void saveAssessmentWithExistingLongFeedbackPreservesFullText() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some submitted text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        Result result = textSubmission.getLatestResult();

        // A long feedback (> soft max) is stored as a short preview on the feedback plus a separate LongFeedbackText holding
        // the full text.
        final String fullLongText = "L".repeat(1500);
        Feedback longFeedback = new Feedback();
        longFeedback.setCredits(1.0);
        longFeedback.setType(FeedbackType.MANUAL_UNREFERENCED);
        longFeedback.setDetailText(fullLongText);
        participationUtilService.addFeedbackToResult(longFeedback, result);
        final long feedbackId = longFeedback.getId();
        assertThat(longFeedback.getHasLongFeedbackText()).as("setup: feedback is stored as long feedback").isTrue();
        assertThat(longFeedbackTextRepository.findByFeedbackId(feedbackId).orElseThrow().getText()).as("setup: full long text persisted").isEqualTo(fullLongText);

        // Re-save the assessment the way the client does: the DTO carries the feedback id and hasLongFeedbackText, but only
        // the PREVIEW detail text (the full long text is never sent to the client).
        FeedbackDTO feedbackDTO = FeedbackDTO.of(longFeedback);
        assertThat(feedbackDTO.hasLongFeedbackText()).isTrue();
        assertThat(feedbackDTO.detailText()).as("read DTO carries only the preview, not the full long text").isNotEqualTo(fullLongText);
        TextAssessmentDTO body = new TextAssessmentDTO(List.of(feedbackDTO), null, null);
        request.putWithResponseBodyAndParams("/api/text/participations/" + textSubmission.getParticipation().getId() + "/results/" + result.getId() + "/text-assessment", body,
                ResultDTO.class, HttpStatus.OK, new LinkedMultiValueMap<>());

        // The full long feedback must survive the re-save: the mapper must not downgrade it to the preview.
        assertThat(longFeedbackTextRepository.findByFeedbackId(feedbackId)).as("long feedback is preserved on re-save").isPresent();
        assertThat(longFeedbackTextRepository.findByFeedbackId(feedbackId).orElseThrow().getText()).as("the full long text is not downgraded to the preview")
                .isEqualTo(fullLongText);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void saveAssessmentWithEditedLongFeedbackUsesRequestDetailText() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some submitted text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        Result result = textSubmission.getLatestResult();

        Feedback longFeedback = new Feedback();
        longFeedback.setCredits(1.0);
        longFeedback.setType(FeedbackType.MANUAL_UNREFERENCED);
        longFeedback.setDetailText("Original long feedback ".repeat(100));
        participationUtilService.addFeedbackToResult(longFeedback, result);
        final long feedbackId = longFeedback.getId();

        FeedbackDTO feedbackDTO = FeedbackDTO.of(longFeedback);
        final String editedLongText = "Edited long feedback ".repeat(100);
        FeedbackDTO editedFeedbackDTO = new FeedbackDTO(feedbackDTO.id(), feedbackDTO.text(), editedLongText, feedbackDTO.hasLongFeedbackText(), feedbackDTO.reference(),
                feedbackDTO.credits(), feedbackDTO.positive(), feedbackDTO.type(), feedbackDTO.visibility(), feedbackDTO.gradingInstruction(), feedbackDTO.testCase(), null);
        TextAssessmentDTO body = new TextAssessmentDTO(List.of(editedFeedbackDTO), null, null);
        request.putWithResponseBodyAndParams("/api/text/participations/" + textSubmission.getParticipation().getId() + "/results/" + result.getId() + "/text-assessment", body,
                ResultDTO.class, HttpStatus.OK, new LinkedMultiValueMap<>());

        assertThat(longFeedbackTextRepository.findByFeedbackId(feedbackId).orElseThrow().getText()).as("edited long feedback text is persisted").isEqualTo(editedLongText);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void saveAssessmentWithExistingLongFeedbackCanBeShortened() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some submitted text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        Result result = textSubmission.getLatestResult();

        Feedback longFeedback = new Feedback();
        longFeedback.setCredits(1.0);
        longFeedback.setType(FeedbackType.MANUAL_UNREFERENCED);
        longFeedback.setDetailText("Original long feedback ".repeat(100));
        participationUtilService.addFeedbackToResult(longFeedback, result);
        final long feedbackId = longFeedback.getId();
        assertThat(longFeedbackTextRepository.findByFeedbackId(feedbackId)).as("setup: long feedback exists").isPresent();

        FeedbackDTO feedbackDTO = FeedbackDTO.of(longFeedback);
        final String editedShortText = "Short edited feedback";
        FeedbackDTO editedFeedbackDTO = new FeedbackDTO(feedbackDTO.id(), feedbackDTO.text(), editedShortText, feedbackDTO.hasLongFeedbackText(), feedbackDTO.reference(),
                feedbackDTO.credits(), feedbackDTO.positive(), feedbackDTO.type(), feedbackDTO.visibility(), feedbackDTO.gradingInstruction(), feedbackDTO.testCase(), null);
        TextAssessmentDTO body = new TextAssessmentDTO(List.of(editedFeedbackDTO), null, null);
        request.putWithResponseBodyAndParams("/api/text/participations/" + textSubmission.getParticipation().getId() + "/results/" + result.getId() + "/text-assessment", body,
                ResultDTO.class, HttpStatus.OK, new LinkedMultiValueMap<>());

        Feedback persistedFeedback = resultRepository.findWithEagerSubmissionAndFeedbackAndAssessmentNoteById(result.getId()).orElseThrow().getFeedbacks().stream()
                .filter(feedback -> Objects.equals(feedback.getId(), feedbackId)).findFirst().orElseThrow();
        assertThat(persistedFeedback.getDetailText()).as("shortened feedback text is persisted").isEqualTo(editedShortText);
        assertThat(persistedFeedback.getHasLongFeedbackText()).as("shortened feedback no longer advertises long text").isFalse();
        assertThat(longFeedbackTextRepository.findByFeedbackId(feedbackId)).as("stale long feedback text is removed").isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void retrieveParticipationForSubmission_studentHidden() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, false);
        textSubmission = textExerciseUtilService.saveTextSubmission(textExercise, textSubmission, TEST_PREFIX + "student1");

        TextParticipationDTO participationWithoutAssessment = request.postWithoutBody("/api/text/text-submissions/" + textSubmission.getId() + "/lock", HttpStatus.OK,
                TextParticipationDTO.class);

        assertThat(participationWithoutAssessment).as("participation with submission was found").isNotNull();
        assertThat(participationWithoutAssessment.submissions().getLast().id()).as("participation with correct text submission was found").isEqualTo(textSubmission.getId());
        assertThat(participationWithoutAssessment.student()).as("student of participation is hidden").isNull();
    }

    @ParameterizedTest
    @CsvSource({ "false,false", "false,true", "true,false", "true,true" })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void retrieveParticipationForSubmission_preservesIndividualAssessmentRegardlessOfDeadline(boolean deadlinePassed, boolean existingAssessment) throws Exception {
        TextSubmission submission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        submission = existingAssessment
                ? textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, submission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1")
                : textExerciseUtilService.saveTextSubmission(textExercise, submission, TEST_PREFIX + "student1");
        var originalResultId = existingAssessment ? submission.getLatestResult().getId() : null;
        exerciseUtilService.updateExerciseDueDate(textExercise.getId(), deadlinePassed ? now().minusDays(1) : now().plusDays(1));

        request.postWithoutBody("/api/text/text-submissions/" + submission.getId() + "/lock", HttpStatus.OK, TextParticipationDTO.class);

        var results = submissionRepository.findByIdWithResultsElseThrow(submission.getId()).getResults();
        if (existingAssessment) {
            assertThat(results).extracting(Result::getId).containsExactly(originalResultId);
        }
        else {
            assertThat(results).hasSize(1);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void retrieveParticipationForSubmissionWithDraftOfAnotherTutor_opensTheDraftWithoutClaimingIt() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, false);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor2");
        Result result = textSubmission.getLatestResult();
        result.setCompletionDate(null); // assessment is still in progress for this test
        resultRepository.save(result);

        TextParticipationDTO participation = request.postWithoutBody("/api/text/text-submissions/" + textSubmission.getId() + "/lock", HttpStatus.OK, TextParticipationDTO.class);

        // Like for the other exercise types, the draft is returned with its assessor, so that the editor opens it read-only
        assertThat(participation).isNotNull();
        var results = participation.submissions().getFirst().results();
        assertThat(results).hasSize(1);
        assertThat(results.getFirst().id()).isEqualTo(result.getId());
        assertThat(results.getFirst().assessor().login()).isEqualTo(TEST_PREFIX + "tutor2");

        // The draft is not claimed and cannot be overridden by the tutor who opened it
        var body = new TextAssessmentDTO(List.of(), null, null);
        request.putWithResponseBodyAndParams("/api/text/participations/" + textSubmission.getParticipation().getId() + "/results/" + result.getId() + "/text-assessment", body,
                ResultDTO.class, HttpStatus.FORBIDDEN, new LinkedMultiValueMap<>());
        assertThat(resultRepository.findByIdWithEagerFeedbacksAndAssessor(result.getId()).orElseThrow().getAssessor().getLogin()).isEqualTo(TEST_PREFIX + "tutor2");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void retrieveParticipationForSubmission_negativeCorrectionRound_badRequest() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmission(textExercise, textSubmission, TEST_PREFIX + "student1");
        var params = new LinkedMultiValueMap<String, String>();
        params.add("correction-round", "-1");

        request.postWithoutBody("/api/text/text-submissions/" + textSubmission.getId() + "/lock", HttpStatus.BAD_REQUEST, TextParticipationDTO.class, params);

        assertThat(resultRepository.existsBySubmissionId(textSubmission.getId())).as("no result is created for a negative correction round").isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void retrieveParticipationForSubmission_correctionRoundBeyondExercise_badRequest() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmission(textExercise, textSubmission, TEST_PREFIX + "student1");
        var params = new LinkedMultiValueMap<String, String>();
        // a course exercise has exactly one correction round, so round 1 is the first round that does not exist
        params.add("correction-round", "1");

        request.postWithoutBody("/api/text/text-submissions/" + textSubmission.getId() + "/lock", HttpStatus.BAD_REQUEST, TextParticipationDTO.class, params);

        assertThat(resultRepository.existsBySubmissionId(textSubmission.getId())).as("no result is created for a correction round the exercise does not have").isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void retrieveParticipationForSubmission_resultOfComplaintResponse_ok() throws Exception {
        TextSubmission textSubmission = textExerciseUtilService.createTextSubmissionWithResultAndAssessor(textExercise, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        Result manualAssessment = textSubmission.getLatestResult();
        manualAssessment.setAssessmentType(AssessmentType.MANUAL);
        manualAssessment = resultRepository.save(manualAssessment);
        AssessmentUpdate assessmentUpdate = complaintUtilService.createComplaintAndResponse(manualAssessment, TEST_PREFIX + "tutor2");
        TextAssessmentUpdateDTO textAssessmentUpdate = new TextAssessmentUpdateDTO(new ArrayList<>(), toComplaintResponseRequestDTO(assessmentUpdate.complaintResponse()), null,
                new HashSet<>());
        request.putWithResponseBody(
                "/api/text/participations/" + textSubmission.getParticipation().getId() + "/submissions/" + textSubmission.getId() + "/text-assessment-after-complaint",
                textAssessmentUpdate, ResultDTO.class, HttpStatus.OK);
        assertThat(resultRepository.existsManualResultBySubmissionIdAndCorrectionRound(textSubmission.getId(), 1)).as("the complaint response is stored as the result of round 1")
                .isTrue();
        long numberOfResults = resultRepository.countBySubmissionId(textSubmission.getId());

        var params = new LinkedMultiValueMap<String, String>();
        // the course exercise has one correction round, but the result of the complaint response exists and can be opened
        params.add("correction-round", "1");
        request.postWithoutBody("/api/text/text-submissions/" + textSubmission.getId() + "/lock", HttpStatus.OK, TextParticipationDTO.class, params);

        assertThat(resultRepository.countBySubmissionId(textSubmission.getId())).as("opening the existing result creates no further result").isEqualTo(numberOfResults);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getTextSubmissionWithoutAssessmentAndLock_correctionRoundBeyondExercise_badRequest() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmission(textExercise, textSubmission, TEST_PREFIX + "student1");
        exerciseDueDatePassed();
        var params = new LinkedMultiValueMap<String, String>();
        params.add("correction-round", "1");

        request.postWithoutBody("/api/text/exercises/" + textExercise.getId() + "/text-submission-without-assessment/lock", HttpStatus.BAD_REQUEST,
                TextSubmissionWithoutAssessmentDTO.class, params);

        assertThat(resultRepository.existsBySubmissionId(textSubmission.getId())).as("no result is created for a correction round the exercise does not have").isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void retrieveParticipationForNonExistingSubmission() throws Exception {
        TextParticipationDTO participation = request.postWithoutBody("/api/text/text-submissions/345395769256365/lock", HttpStatus.NOT_FOUND, TextParticipationDTO.class);
        assertThat(participation).as("participation should not be found").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testDeleteTextExampleAssessment_asTutor_forbidden() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "instructor1");
        final var exampleSubmission = ParticipationFactory.generateExampleSubmission(textSubmission, textExercise, true);
        participationUtilService.addExampleSubmission(exampleSubmission);
        request.delete("/api/text/exercises/" + exampleSubmission.getExercise().getId() + "/example-submissions/" + exampleSubmission.getId() + "/example-text-assessment/feedback",
                HttpStatus.FORBIDDEN);
        assertThat(exampleParticipationRepository.findByIdWithEagerResultAndFeedbackElseThrow(exampleSubmission.getId()).getSubmission().getLatestResult()).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void openingAnExampleAsStudentWork_notFound() throws Exception {
        var withoutAssessment = participationUtilService.addExampleSubmission(participationUtilService.generateExampleSubmission("Example text", textExercise));
        var withAssessment = participationUtilService.addExampleSubmission(participationUtilService.generateExampleSubmission("Assessed example text", textExercise));
        participationUtilService.addResultToSubmission(withAssessment.getSubmission(), AssessmentType.MANUAL, textExercise.getId());
        long resultId = exampleParticipationRepository.findByIdWithEagerResultAndFeedbackElseThrow(withAssessment.getId()).getSubmission().getLatestResult().getId();

        for (var example : List.of(withoutAssessment, withAssessment)) {
            request.postWithoutBody("/api/text/text-submissions/" + example.getSubmission().getId() + "/lock", HttpStatus.NOT_FOUND, TextParticipationDTO.class);
        }

        assertThat(exampleParticipationRepository.findByIdWithEagerResultAndFeedbackElseThrow(withoutAssessment.getId()).getSubmission().getResults())
                .as("no draft was started on the example").isEmpty();
        assertThat(exampleParticipationRepository.findByIdWithEagerResultAndFeedbackElseThrow(withAssessment.getId()).getSubmission().getResults()).singleElement()
                .satisfies(result -> {
                    assertThat(result.getId()).isEqualTo(resultId);
                    assertThat(result.getAssessor()).as("the tutor did not claim the example assessment").isNull();
                });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteTextExampleAssessment() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "instructor1");
        final var exampleSubmission = ParticipationFactory.generateExampleSubmission(textSubmission, textExercise, true);
        participationUtilService.addExampleSubmission(exampleSubmission);
        request.delete("/api/text/exercises/" + exampleSubmission.getExercise().getId() + "/example-submissions/" + exampleSubmission.getId() + "/example-text-assessment/feedback",
                HttpStatus.NO_CONTENT);
        assertThat(exampleParticipationRepository.findByIdWithEagerResultAndFeedbackElseThrow(exampleSubmission.getId()).getSubmission().getLatestResult()).isNull();
        assertThat(textBlockRepository.findAllBySubmissionId(exampleSubmission.getSubmission().getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteTextExampleAssessment_wrongExerciseId() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "instructor1");
        final var exampleSubmission = ParticipationFactory.generateExampleSubmission(textSubmission, textExercise, true);
        participationUtilService.addExampleSubmission(exampleSubmission);
        long randomId = 4532;
        request.delete("/api/text/exercises/" + randomId + "/example-submissions/" + exampleSubmission.getId() + "/example-text-assessment/feedback", HttpStatus.BAD_REQUEST);
        assertThat(exampleParticipationRepository.findByIdWithEagerResultAndFeedbackElseThrow(exampleSubmission.getId()).getSubmission().getLatestResult().getFeedbacks())
                .isEmpty();
        assertThat(textBlockRepository.findAllBySubmissionId(exampleSubmission.getSubmission().getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getTextSubmissionWithResultId() throws Exception {
        TextSubmission submission = ParticipationFactory.generateTextSubmission("asdf", null, true);
        submission = (TextSubmission) participationUtilService.addSubmissionWithTwoFinishedResultsWithAssessor(textExercise, submission, TEST_PREFIX + "student1",
                TEST_PREFIX + "tutor1");
        Result storedResult = submission.getResultForCorrectionRound(1);
        var params = new LinkedMultiValueMap<String, String>();
        params.add("resultId", String.valueOf(storedResult.getId()));
        TextParticipationDTO participation = request.get("/api/text/text-submissions/" + submission.getId() + "/for-assessment", HttpStatus.OK, TextParticipationDTO.class, params);

        assertThat(participation.submissions().stream().findFirst()).isPresent();
        assertThat(participation.submissions().getFirst().results()).isNotNull().extracting(ResultDTO::id).contains(storedResult.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getTextSubmissionWithResultIdAsTutor_badRequest() throws Exception {
        TextSubmission submission = ParticipationFactory.generateTextSubmission("asdf", null, true);
        submission = (TextSubmission) participationUtilService.addSubmissionWithTwoFinishedResultsWithAssessor(textExercise, submission, TEST_PREFIX + "student1",
                TEST_PREFIX + "tutor1");
        Result storedResult = submission.getResultForCorrectionRound(0);
        var params = new LinkedMultiValueMap<String, String>();
        params.add("resultId", String.valueOf(storedResult.getId()));
        request.get("/api/text/text-submissions/" + submission.getId() + "/for-assessment", HttpStatus.FORBIDDEN, TextParticipationDTO.class, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void updateTextAssessmentAfterComplaint_wrongParticipationId() throws Exception {
        TextSubmission textSubmission = textExerciseUtilService.createTextSubmissionWithResultAndAssessor(textExercise, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        AssessmentUpdate assessmentUpdate = complaintUtilService.createComplaintAndResponse(textSubmission.getLatestResult(), TEST_PREFIX + "tutor2");
        TextAssessmentUpdateDTO textAssessmentUpdate = new TextAssessmentUpdateDTO(new ArrayList<>(), toComplaintResponseRequestDTO(assessmentUpdate.complaintResponse()), null,
                new HashSet<>());

        long randomId = 12354;
        ResultDTO updatedResult = request.putWithResponseBody(
                "/api/text/participations/" + randomId + "/submissions/" + textSubmission.getId() + "/text-assessment-after-complaint", textAssessmentUpdate, ResultDTO.class,
                HttpStatus.BAD_REQUEST);

        assertThat(updatedResult).as("updated result found").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void updateTextAssessmentAfterComplaint_studentHidden() throws Exception {
        TextSubmission textSubmission = textExerciseUtilService.createTextSubmissionWithResultAndAssessor(textExercise, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        AssessmentUpdate assessmentUpdate = complaintUtilService.createComplaintAndResponse(textSubmission.getLatestResult(), TEST_PREFIX + "tutor2");
        TextAssessmentUpdateDTO textAssessmentUpdate = new TextAssessmentUpdateDTO(new ArrayList<>(), toComplaintResponseRequestDTO(assessmentUpdate.complaintResponse()), null,
                new HashSet<>());

        ResultDTO updatedResult = request.putWithResponseBody(
                "/api/text/participations/" + textSubmission.getParticipation().getId() + "/submissions/" + textSubmission.getId() + "/text-assessment-after-complaint",
                textAssessmentUpdate, ResultDTO.class, HttpStatus.OK);

        assertThat(updatedResult).as("updated result found").isNotNull();
        // The student of the participation is hidden for non-instructors: ResultDTO.participation() (ParticipationDTO) structurally carries no student field.
        assertThat(updatedResult.participation()).as("participation of result is present (student is structurally omitted)").isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void updateTextAssessmentAfterComplaint_withTextBlocks() throws Exception {
        // Setup
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("This is Part 1, and this is Part 2. There is also Part 3.", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        textExerciseUtilService.addAndSaveTextBlocksToTextSubmission(Set.of(new TextBlock().startIndex(0).endIndex(15).automatic(),
                new TextBlock().startIndex(16).endIndex(35).automatic(), new TextBlock().startIndex(36).endIndex(57).automatic()), textSubmission);

        Result textAssessment = textSubmission.getLatestResult();
        complaintRepo.save(new Complaint().result(textAssessment).complaintText("This is not fair"));

        // Get Text Submission and Complaint
        request.postWithoutBody("/api/text/text-submissions/" + textSubmission.getId() + "/lock", HttpStatus.OK, TextParticipationDTO.class);
        final ComplaintDTO complaintDto = request.get("/api/assessment/complaints/for-assessment?submissionId=" + textSubmission.getId(), HttpStatus.OK, ComplaintDTO.class);
        final Complaint complaint = complaintRepo.findById(complaintDto.id()).orElseThrow();
        // Accept Complaint and update Assessment
        ComplaintResponse complaintResponse = complaintUtilService.createInitialEmptyResponse(TEST_PREFIX + "tutor2", complaint);
        complaintResponse.getComplaint().setAccepted(false);
        complaintResponse.setResponseText("rejected");

        final var assessmentUpdate = new TextAssessmentUpdateDTO(new ArrayList<>(), toComplaintResponseRequestDTO(complaintResponse), null, new HashSet<>());
        ResultDTO updatedResult = request.putWithResponseBody(
                "/api/text/participations/" + textSubmission.getParticipation().getId() + "/submissions/" + textSubmission.getId() + "/text-assessment-after-complaint",
                assessmentUpdate, ResultDTO.class, HttpStatus.OK);

        assertThat(updatedResult).as("updated result found").isNotNull();
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void saveAssessmentOfResultReplacedAfterAcceptedComplaint_badRequest(boolean submit) throws Exception {
        TextSubmission textSubmission = submitAssessmentAndAcceptComplaint();
        long participationId = textSubmission.getParticipation().getId();
        Result originalResult = textSubmission.getLatestResult();
        Result storedOriginalResult = resultRepository.findByIdWithEagerFeedbacksElseThrow(originalResult.getId());
        Result complaintResult = resultWithNewestCompletionDate(textSubmission);
        TextAssessmentDTO staleAssessment = new TextAssessmentDTO(storedOriginalResult.getFeedbacks().stream().map(FeedbackDTO::of).toList(), Set.of(), null);

        saveOrSubmitTextAssessment(participationId, originalResult.getId(), staleAssessment, submit, HttpStatus.BAD_REQUEST);

        Result originalAfterRequest = resultRepository.findByIdWithEagerFeedbacksElseThrow(originalResult.getId());
        assertThat(originalAfterRequest.getScore()).as("the replaced result keeps its score").isEqualTo(60.0);
        assertThat(originalAfterRequest.getCompletionDate().toInstant()).as("the replaced result does not become the newest one")
                .isEqualTo(storedOriginalResult.getCompletionDate().toInstant());
        Result counted = resultWithNewestCompletionDate(textSubmission);
        assertThat(counted.getId()).as("the result of the accepted complaint still counts").isEqualTo(complaintResult.getId());
        assertThat(counted.getScore()).isEqualTo(90.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void submitAssessmentOfResultCreatedByAcceptedComplaint_ok() throws Exception {
        TextSubmission textSubmission = submitAssessmentAndAcceptComplaint();
        Result complaintResult = resultWithNewestCompletionDate(textSubmission);
        Feedback fullPoints = new Feedback().credits(10.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("Full points");

        ResultDTO overridden = saveOrSubmitTextAssessment(textSubmission.getParticipation().getId(), complaintResult.getId(),
                new TextAssessmentDTO(List.of(FeedbackDTO.of(fullPoints)), Set.of(), null), true, HttpStatus.OK);

        assertThat(overridden.id()).isEqualTo(complaintResult.getId());
        assertThat(resultRepository.findByIdElseThrow(complaintResult.getId()).getScore()).isEqualTo(100.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void submitAssessmentOfResultReplacedAfterComplaintWhoseCopyBecameManual_badRequest() throws Exception {
        TextSubmission textSubmission = submitAssessmentAndAcceptComplaint();
        Result originalResult = resultRepository.findByIdWithEagerFeedbacksElseThrow(textSubmission.getLatestResult().getId());
        originalResult.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        resultRepository.save(originalResult);
        Result complaintResult = resultWithNewestCompletionDate(textSubmission);
        complaintResult.setAssessmentType(AssessmentType.MANUAL);
        resultRepository.save(complaintResult);
        TextAssessmentDTO staleAssessment = new TextAssessmentDTO(originalResult.getFeedbacks().stream().map(FeedbackDTO::of).toList(), Set.of(), null);

        saveOrSubmitTextAssessment(textSubmission.getParticipation().getId(), originalResult.getId(), staleAssessment, true, HttpStatus.BAD_REQUEST);

        assertThat(resultWithNewestCompletionDate(textSubmission).getId()).as("the copy of the complaint still counts after its type changed").isEqualTo(complaintResult.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void submitAssessmentOfAnsweredComplaintWithUnrelatedNewerResult_ok(boolean unfinishedCopy) throws Exception {
        textExercise.setMaxPoints(10.0);
        exerciseRepository.save(textExercise);
        exerciseDueDatePassed();
        TextSubmission textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise,
                ParticipationFactory.generateTextSubmission("Some submitted text", Language.ENGLISH, true), TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        Result originalResult = resultRepository.findByIdElseThrow(textSubmission.getLatestResult().getId());
        originalResult.setHasComplaint(true);
        originalResult.setAssessmentType(AssessmentType.MANUAL);
        resultRepository.save(originalResult);
        Complaint rejectedComplaint = complaintUtilService.createComplaintAndResponse(originalResult, TEST_PREFIX + "instructor1").complaintResponse().getComplaint();
        complaintRepo.save(rejectedComplaint);
        assertThat(complaintRepo.findByResultId(originalResult.getId()).orElseThrow().isAccepted()).as("the complaint is stored as answered").isFalse();
        Result newerResult = new Result().submission(textSubmission).exerciseId(textExercise.getId());
        if (unfinishedCopy) {
            newerResult.setAssessmentType(AssessmentType.MANUAL);
        }
        else {
            newerResult.setAssessmentType(AssessmentType.AUTOMATIC_ATHENA);
            newerResult.setCompletionDate(now());
        }
        resultRepository.save(newerResult);
        Feedback sevenPoints = new Feedback().credits(7.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("Seven points");

        ResultDTO overridden = saveOrSubmitTextAssessment(textSubmission.getParticipation().getId(), originalResult.getId(),
                new TextAssessmentDTO(List.of(FeedbackDTO.of(sevenPoints)), Set.of(), null), true, HttpStatus.OK);

        assertThat(overridden.score()).as("a newer result that is not a finished copy of the complaint does not lock the original").isEqualTo(70.0);
    }

    /**
     * @param textSubmission the submission whose participation is looked at
     * @return the result of the participation with the newest completion date, which is the one the student's score is based on
     */
    private Result resultWithNewestCompletionDate(TextSubmission textSubmission) {
        return resultRepository.findAllBySubmissionParticipationIdOrderByCompletionDateDesc(textSubmission.getParticipation().getId()).getFirst();
    }

    /**
     * Follows the steps of the bug report: the instructor submits 6 of 10 points, the student complains and the complaint is accepted with 9 points.
     *
     * @return the submission, whose latest result in the returned object is still the original one
     */
    private TextSubmission submitAssessmentAndAcceptComplaint() throws Exception {
        textExercise.setMaxPoints(10.0);
        exerciseRepository.save(textExercise);
        exerciseDueDatePassed();
        TextSubmission textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise,
                ParticipationFactory.generateTextSubmission("Some submitted text", Language.ENGLISH, true), TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        long participationId = textSubmission.getParticipation().getId();
        Result originalResult = textSubmission.getLatestResult();
        Feedback sixPoints = new Feedback().credits(6.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("Six points");
        ResultDTO assessed = saveOrSubmitTextAssessment(participationId, originalResult.getId(), new TextAssessmentDTO(List.of(FeedbackDTO.of(sixPoints)), Set.of(), null), true,
                HttpStatus.OK);
        assertThat(assessed.score()).isEqualTo(60.0);
        Result assessedResult = resultRepository.findByIdElseThrow(originalResult.getId());
        assessedResult.setHasComplaint(true);
        resultRepository.save(assessedResult);

        ComplaintResponse complaintResponse = complaintUtilService.createComplaintAndResponse(originalResult, TEST_PREFIX + "instructor1").complaintResponse();
        complaintResponse.getComplaint().setAccepted(true);
        complaintResponse.setResponseText("accepted");
        Feedback ninePoints = new Feedback().credits(9.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("Nine points");
        ResultDTO complaintResult = request.putWithResponseBody(
                "/api/text/participations/" + participationId + "/submissions/" + textSubmission.getId() + "/text-assessment-after-complaint",
                new TextAssessmentUpdateDTO(List.of(FeedbackDTO.of(ninePoints)), toComplaintResponseRequestDTO(complaintResponse), null, Set.of()), ResultDTO.class, HttpStatus.OK);
        assertThat(complaintResult.id()).isNotEqualTo(originalResult.getId());
        assertThat(complaintResult.score()).isEqualTo(90.0);
        return textSubmission;
    }

    private static Long participationId(TextSubmissionWithoutAssessmentDTO submissionWithoutAssessment) {
        return submissionWithoutAssessment.participation().id();
    }

    private static ResultDTO latestResult(TextSubmissionWithoutAssessmentDTO submissionWithoutAssessment) {
        return submissionWithoutAssessment.participation().submissions().getLast().results().getLast();
    }

    private static Long latestResultId(TextSubmissionWithoutAssessmentDTO submissionWithoutAssessment) {
        return latestResult(submissionWithoutAssessment).id();
    }

    private static Long submissionId(TextSubmissionWithoutAssessmentDTO submissionWithoutAssessment) {
        return submissionWithoutAssessment.id();
    }

    private static List<TextBlockDTO> blocksOf(TextSubmissionWithoutAssessmentDTO submissionWithoutAssessment) {
        return submissionWithoutAssessment.participation().submissions().getLast().blocks();
    }

    private static ComplaintResponseRequestDTO toComplaintResponseRequestDTO(ComplaintResponse complaintResponse) {
        Complaint complaint = complaintResponse.getComplaint();
        return new ComplaintResponseRequestDTO(complaintResponse.getId(), complaintResponse.getResponseText(),
                new ComplaintResponseRequestDTO.ComplaintRequestDTO(complaint.getId(), complaint.isAccepted()));
    }

    private TextSubmissionWithoutAssessmentDTO prepareSubmission() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textExerciseUtilService.saveTextSubmission(textExercise, textSubmission, TEST_PREFIX + "student1");
        exerciseDueDatePassed();

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();

        return request.postWithoutBody("/api/text/exercises/" + textExercise.getId() + "/text-submission-without-assessment/lock", HttpStatus.OK,
                TextSubmissionWithoutAssessmentDTO.class, params);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    @ValueSource(booleans = { true, false })
    void saveOrSubmitTextAssessment_studentHidden(boolean submit) throws Exception {
        TextSubmissionWithoutAssessmentDTO submissionWithoutAssessment = prepareSubmission();
        final TextAssessmentDTO textAssessmentDTO = new TextAssessmentDTO(new ArrayList<>(), null, null);

        var latestResultId = latestResultId(submissionWithoutAssessment);
        assertThat(latestResultId).isNotNull();
        ResultDTO result = saveOrSubmitTextAssessment(participationId(submissionWithoutAssessment), latestResultId, textAssessmentDTO, submit, HttpStatus.OK);
        assertThat(result).as("saved result found").isNotNull();
        // The student of the participation is hidden for non-instructors: ResultDTO.participation() (ParticipationDTO) structurally carries no student field.
        assertThat(result.participation()).as("participation of result is present (student is structurally omitted)").isNotNull();
    }

    @ParameterizedTest
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    @ValueSource(booleans = { true, false })
    void saveOrSubmitTextAssessment_privateNoteSurvivesReload(boolean submit) throws Exception {
        TextSubmissionWithoutAssessmentDTO submission = prepareSubmission();
        String note = "Private tutor note.\nThis must survive reopening the assessment and stay hidden from the student.";
        ResultDTO saved = saveOrSubmitTextAssessment(participationId(submission), latestResultId(submission), new TextAssessmentDTO(List.of(), null, note), submit, HttpStatus.OK);
        assertThat(saved.assessmentNote()).isNotNull();

        TextParticipationDTO reloaded = request.postWithoutBody("/api/text/text-submissions/" + submissionId(submission) + "/lock", HttpStatus.OK, TextParticipationDTO.class);
        ResultDTO reloadedResult = reloaded.submissions().getLast().results().getLast();
        assertThat(reloadedResult.id()).isEqualTo(saved.id());
        assertThat(reloadedResult.assessmentNote()).as("the assessment reload includes the saved private tutor note").isNotNull();
        assertThat(reloadedResult.assessmentNote().id()).isEqualTo(saved.assessmentNote().id());
        assertThat(reloadedResult.assessmentNote().note()).isEqualTo(note);

        TextExercise persistedExercise = textExerciseRepository.findByIdElseThrow(textExercise.getId());
        persistedExercise.setAssessmentDueDate(now().minusMinutes(1));
        textExerciseRepository.save(persistedExercise);
        userUtilService.changeUser(TEST_PREFIX + "student1");
        TextParticipationDTO studentParticipation = request.get("/api/text/participations/" + participationId(submission) + "/text-editor", HttpStatus.OK,
                TextParticipationDTO.class);
        List<ResultDTO> visibleResults = studentParticipation.submissions().getLast().results();
        if (submit) {
            assertThat(visibleResults).isNotEmpty();
        }
        if (visibleResults != null) {
            assertThat(visibleResults).allSatisfy(result -> assertThat(result.assessmentNote()).isNull());
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void submitTextAssessment_withOmittedFeedbacks_doesNotFail() throws Exception {
        TextSubmissionWithoutAssessmentDTO submissionWithoutAssessment = prepareSubmission();
        // feedbacks omitted entirely (null), not just an empty list: this used to NPE/500 on the unguarded feedbacks.stream() path.
        final TextAssessmentDTO textAssessmentDTO = new TextAssessmentDTO(null, null, null);

        ResultDTO result = request.postWithResponseBody(
                "/api/text/participations/" + participationId(submissionWithoutAssessment) + "/results/" + latestResultId(submissionWithoutAssessment) + "/submit-text-assessment",
                textAssessmentDTO, ResultDTO.class, HttpStatus.OK);

        assertThat(result).as("submitting an assessment with omitted feedbacks returns 200 (not 500)").isNotNull();
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    @ValueSource(booleans = { true, false })
    void saveOrSubmitTextAssessment_wrongParticipationId(boolean submit) throws Exception {
        TextSubmissionWithoutAssessmentDTO submissionWithoutAssessment = prepareSubmission();
        final TextAssessmentDTO textAssessmentDTO = new TextAssessmentDTO(new ArrayList<>(), null, null);

        var latestResultId = latestResultId(submissionWithoutAssessment);
        assertThat(latestResultId).isNotNull();
        ResultDTO result = saveOrSubmitTextAssessment(1343L, latestResultId, textAssessmentDTO, submit, HttpStatus.BAD_REQUEST);
        assertThat(result).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getResult_studentHidden() throws Exception {
        int submissionCount = 5;
        int submissionSize = 4;
        var textBlocks = TextExerciseFactory.generateTextBlocks(submissionCount * submissionSize);
        var students = IntStream.rangeClosed(1, submissionCount).mapToObj(i -> userUtilService.getUserByLogin(TEST_PREFIX + "student" + i)).toList();
        TextExercise textExercise = textExerciseUtilService.createSampleTextExerciseWithSubmissions(course, new ArrayList<>(textBlocks), students, submissionSize);
        textBlocks.forEach(TextBlock::computeId);
        textBlockRepository.saveAll(textBlocks);

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();

        TextSubmissionWithoutAssessmentDTO submissionWithoutAssessment = request.postWithoutBody(
                "/api/text/exercises/" + textExercise.getId() + "/text-submission-without-assessment/lock", HttpStatus.OK, TextSubmissionWithoutAssessmentDTO.class, params);
        final ResultDTO result = submissionWithoutAssessment.participation().submissions().getLast().results().getLast();
        assertThat(result).as("saved result found").isNotNull();
        assertThat(submissionWithoutAssessment.participation().student()).as("student of participation is hidden").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getParticipationForNonTextExercise() throws Exception {
        FileUploadExercise fileUploadExercise = FileUploadExerciseFactory.generateFileUploadExercise(now().minusDays(1), now().plusDays(1), now().plusDays(2), "png,pdf",
                textExercise.getCourseViaExerciseGroupOrCourseMember());
        exerciseRepository.save(fileUploadExercise);

        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessorFeedback(fileUploadExercise, fileUploadSubmission, TEST_PREFIX + "student1",
                TEST_PREFIX + "tutor1", new ArrayList<>());

        final TextSubmissionWithoutAssessmentDTO participation = request.get("/api/text/exercises/" + fileUploadExercise.getId() + "/text-submission-without-assessment",
                HttpStatus.BAD_REQUEST, TextSubmissionWithoutAssessmentDTO.class);

        assertThat(participation).as("no result should be returned when exercise is not a text exercise").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getDataForTextEditor_assessorHidden() throws Exception {
        exerciseUtilService.updateAssessmentDueDate(textExercise.getId(), null);
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");

        TextParticipationDTO participation = request.get("/api/text/text-editor/" + textSubmission.getParticipation().getId(), HttpStatus.OK, TextParticipationDTO.class);

        assertThat(participation).as("participation found").isNotNull();
        assertThat(participation.submissions().getLast().results().getFirst()).as("result found").isNotNull();
        assertThat(participation.submissions().getLast().results().getFirst().assessor()).as("assessor of participation is hidden").isNull();
        assertThat(participation.exercise().course()).as("course projection is present for the complaint section").isNotNull();
        assertThat(participation.exercise().course().complaintsEnabled()).as("student complaint section reads course.complaintsEnabled").isTrue();
        assertThat(participation.exercise().course().requestMoreFeedbackEnabled()).as("student complaint section reads course.requestMoreFeedbackEnabled").isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getDataForTextEditorForNonTextExercise_badRequest() throws Exception {
        FileUploadExercise fileUploadExercise = FileUploadExerciseFactory.generateFileUploadExercise(now().minusDays(1), now().plusDays(1), now().plusDays(2), "png,pdf",
                textExercise.getCourseViaExerciseGroupOrCourseMember());
        exerciseRepository.save(fileUploadExercise);

        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessorFeedback(fileUploadExercise, fileUploadSubmission, TEST_PREFIX + "student1",
                TEST_PREFIX + "tutor1", new ArrayList<>());

        request.get("/api/text/text-editor/" + fileUploadSubmission.getParticipation().getId(), HttpStatus.BAD_REQUEST, TextParticipationDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getDataForTextEditor_hasTextBlocks() throws Exception {
        exerciseUtilService.updateAssessmentDueDate(textExercise.getId(), null);
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        var textBlocks = TextExerciseFactory.generateTextBlocks(1);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        textExerciseUtilService.addAndSaveTextBlocksToTextSubmission(textBlocks, textSubmission);

        TextParticipationDTO participation = request.get("/api/text/text-editor/" + textSubmission.getParticipation().getId(), HttpStatus.OK, TextParticipationDTO.class);

        final var submission = participation.submissions().getLast();
        assertThat(submission.blocks()).isNotNull();
        assertThat(submission.blocks()).isNotEmpty();
    }

    @ParameterizedTest
    @CsvSource({ "pending,false", "failed,false", "expired,false", "pending,true", "failed,true", "expired,true" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getDataForTextEditorRetainsReleasedManualFeedbackAndAthenaRequestHistory(String requestState, boolean withoutAssessmentDueDate) throws Exception {
        exerciseUtilService.updateAssessmentDueDate(textExercise.getId(), withoutAssessmentDueDate ? null : now().minusDays(1));
        TextSubmission submission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        submission = textExerciseUtilService.saveTextSubmission(textExercise, submission, TEST_PREFIX + "student1");
        participationUtilService.addResultToSubmission(AssessmentType.MANUAL, now().minusHours(4), submission);
        Result successfulAthena = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC_ATHENA, now().minusHours(3), submission);
        successfulAthena.setAssessor(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        resultRepository.save(successfulAthena);
        Result manual = participationUtilService.addResultToSubmission(AssessmentType.MANUAL, now().minusHours(2), submission);
        manual.setScore(80.0);
        manual.setAssessor(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        resultRepository.save(manual);
        participationUtilService.addFeedbackToResult(new Feedback().detailText("Released manual feedback").type(FeedbackType.MANUAL), manual);
        textExerciseUtilService.addAndSaveTextBlocksToTextSubmission(TextExerciseFactory.generateTextBlocks(1), submission);
        var requestCompletionDate = now().truncatedTo(MILLIS);
        Result requestResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC_ATHENA,
                "pending".equals(requestState) ? requestCompletionDate.plusMinutes(5) : requestCompletionDate.minusMinutes(5), submission);
        requestResult.setSuccessful("failed".equals(requestState) ? false : null);
        requestResult.setAssessor(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        resultRepository.save(requestResult);

        TextParticipationDTO response = request.get("/api/text/text-editor/" + submission.getParticipation().getId(), HttpStatus.OK, TextParticipationDTO.class);

        var returnedSubmission = response.submissions().getLast();
        assertThat(returnedSubmission.results()).extracting(ResultDTO::id).containsExactlyInAnyOrder(successfulAthena.getId(), manual.getId(), requestResult.getId());
        var returnedManual = returnedSubmission.results().stream().filter(result -> result.id().equals(manual.getId())).findFirst().orElseThrow();
        assertThat(returnedManual.score()).isEqualTo(80.0);
        assertThat(returnedManual.feedbacks()).extracting(FeedbackDTO::detailText).containsExactly("Released manual feedback");
        assertThat(returnedSubmission.blocks()).hasSize(1);
        assertThat(returnedSubmission.results()).allSatisfy(result -> assertThat(result.assessor()).isNull());
        var returnedRequest = returnedSubmission.results().stream().filter(result -> result.id().equals(requestResult.getId())).findFirst().orElseThrow();
        assertThat(returnedRequest.successful()).isEqualTo(requestResult.isSuccessful());
        assertThat(returnedRequest.completionDate().toInstant()).isEqualTo(requestResult.getCompletionDate().toInstant());

        TextParticipationDTO explicitResponse = request.get("/api/text/text-editor/" + submission.getParticipation().getId() + "?resultId=" + manual.getId(), HttpStatus.OK,
                TextParticipationDTO.class);
        assertThat(explicitResponse.submissions().getLast().results()).extracting(ResultDTO::id).containsExactly(manual.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getDataForTextEditorRetainsAthenaHistoryWithoutPublishingManualFeedback() throws Exception {
        exerciseUtilService.updateAssessmentDueDate(textExercise.getId(), now().plusDays(1));
        TextSubmission submission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        submission = textExerciseUtilService.saveTextSubmission(textExercise, submission, TEST_PREFIX + "student1");
        Result successfulAthena = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC_ATHENA, now().minusHours(3), submission);
        Result manual = participationUtilService.addResultToSubmission(AssessmentType.MANUAL, now().minusHours(2), submission);
        Result pending = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC_ATHENA, now().plusMinutes(5), submission);
        pending.setSuccessful(null);
        pending.setAssessor(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        resultRepository.save(pending);

        TextParticipationDTO response = request.get("/api/text/text-editor/" + submission.getParticipation().getId(), HttpStatus.OK, TextParticipationDTO.class);

        assertThat(response.submissions().getLast().results()).extracting(ResultDTO::id).containsExactlyInAnyOrder(successfulAthena.getId(), pending.getId());
        assertThat(response.submissions().getLast().results()).allSatisfy(result -> assertThat(result.assessor()).isNull());
        request.get("/api/text/text-editor/" + submission.getParticipation().getId() + "?resultId=" + manual.getId(), HttpStatus.NOT_FOUND, TextParticipationDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getDataForTextEditorRetainsPendingOnlyRequestWithoutAssessor() throws Exception {
        TextSubmission submission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        submission = textExerciseUtilService.saveTextSubmission(textExercise, submission, TEST_PREFIX + "student1");
        Result pending = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC_ATHENA, now().plusMinutes(5), submission);
        pending.setSuccessful(null);
        pending.setAssessor(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        resultRepository.save(pending);

        TextParticipationDTO response = request.get("/api/text/text-editor/" + submission.getParticipation().getId(), HttpStatus.OK, TextParticipationDTO.class);

        assertThat(response.submissions().getLast().results()).singleElement().satisfies(result -> {
            assertThat(result.id()).isEqualTo(pending.getId());
            assertThat(result.successful()).isNull();
            assertThat(result.assessor()).isNull();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldReturnSpecificResultWhenResultIdProvided() throws Exception {
        exerciseUtilService.updateAssessmentDueDate(textExercise.getId(), null);
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");

        // Reload submission to avoid detached entity issues
        textSubmission = textSubmissionRepository.findWithEagerResultsAndFeedbackAndTextBlocksById(textSubmission.getId()).orElseThrow();
        Long firstResultId = textSubmission.getFirstResult().getId();

        // Add a second result (simulating Athena assessment)
        Result secondResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC_ATHENA, now(), textSubmission);
        secondResult.setScore(85.0);
        secondResult = resultRepository.save(secondResult);

        // The failed Athena result remains in the request history alongside the latest manual assessment.
        TextParticipationDTO actualParticipationWithoutParam = request.get("/api/text/text-editor/" + textSubmission.getParticipation().getId(), HttpStatus.OK,
                TextParticipationDTO.class);
        final var actualSubmissionWithoutParam = actualParticipationWithoutParam.submissions().getLast();
        assertThat(actualSubmissionWithoutParam.results()).extracting(ResultDTO::id).containsExactlyInAnyOrder(firstResultId, secondResult.getId());

        // With resultId parameter - should get only the specific result
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("resultId", firstResultId.toString());
        TextParticipationDTO actualParticipationWithParam = request.get(
                "/api/text/text-editor/" + textSubmission.getParticipation().getId() + "?"
                        + params.toSingleValueMap().entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).reduce((a, b) -> a + "&" + b).orElse(""),
                HttpStatus.OK, TextParticipationDTO.class);
        final var actualSubmissionWithParam = actualParticipationWithParam.submissions().getLast();
        assertThat(actualSubmissionWithParam.results()).hasSize(1);
        assertThat(actualSubmissionWithParam.results().getFirst().id()).isEqualTo(firstResultId);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldReturn404WhenResultIdDoesNotExist() throws Exception {
        exerciseUtilService.updateAssessmentDueDate(textExercise.getId(), null);
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");

        long nonExistentResultId = Long.MAX_VALUE;
        request.get("/api/text/text-editor/" + textSubmission.getParticipation().getId() + "?resultId=" + nonExistentResultId, HttpStatus.NOT_FOUND, TextParticipationDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldReturn404WhenResultIdBelongsToDifferentSubmission() throws Exception {
        exerciseUtilService.updateAssessmentDueDate(textExercise.getId(), null);

        // Create student1's submission with a result
        TextSubmission student1Submission = ParticipationFactory.generateTextSubmission("Student 1 text", Language.ENGLISH, true);
        student1Submission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, student1Submission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");

        // Create student2's submission with a result
        TextSubmission student2Submission = ParticipationFactory.generateTextSubmission("Student 2 text", Language.ENGLISH, true);
        student2Submission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, student2Submission, TEST_PREFIX + "student2", TEST_PREFIX + "tutor1");
        student2Submission = textSubmissionRepository.findWithEagerResultsAndFeedbackAndTextBlocksById(student2Submission.getId()).orElseThrow();
        Long student2ResultId = student2Submission.getFirstResult().getId();

        // Student1 requests their own participation but with student2's resultId - should be 404
        request.get("/api/text/text-editor/" + student1Submission.getParticipation().getId() + "?resultId=" + student2ResultId, HttpStatus.NOT_FOUND, TextParticipationDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void getDataForTextEditor_asOtherStudent() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        request.get("/api/text/text-editor/" + textSubmission.getParticipation().getId(), HttpStatus.FORBIDDEN, TextParticipationDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getDataForTextEditor_BeforeExamPublishDate_Forbidden() throws Exception {
        // create exam
        Exam exam = examUtilService.addExamWithExerciseGroup(course, true);
        exam.setStartDate(now().minusHours(2));
        exam.setEndDate(now().minusHours(1));
        exam.setVisibleDate(now().minusHours(3));
        exam.setPublishResultsDate(now().plusHours(3));

        // creating exercise
        ExerciseGroup exerciseGroup = exam.getExerciseGroups().getFirst();

        TextExercise textExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup);
        exerciseGroup.addExercise(textExercise);
        exerciseGroupRepository.save(exerciseGroup);
        textExercise = exerciseRepository.save(textExercise);

        examTestRepository.save(exam);

        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        request.get("/api/text/text-editor/" + textSubmission.getParticipation().getId(), HttpStatus.FORBIDDEN, TextParticipationDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getDataForTextEditor_practiceExam() throws Exception {
        var student = TEST_PREFIX + "student1";
        // create exam
        Exam exam = examUtilService.addPracticeExamWithExerciseGroup(course, true);
        exam.setStartDate(now().minusHours(2));
        exam.setEndDate(now().minusHours(1));
        exam.setVisibleDate(now().minusHours(3));

        ExerciseGroup exerciseGroup = exam.getExerciseGroups().getFirst();
        TextExercise textExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup);
        exerciseGroup.addExercise(textExercise);
        exerciseGroupRepository.save(exerciseGroup);
        textExercise = exerciseRepository.save(textExercise);

        examTestRepository.save(exam);

        examUtilService.addStudentExamWithUser(exam, student);

        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmission(textExercise, textSubmission, student);
        var participation = request.get("/api/text/text-editor/" + textSubmission.getParticipation().getId(), HttpStatus.OK, TextParticipationDTO.class);
        assertThat(participation).isNotNull();
        assertThat(participation.submissions()).extracting(TextSubmissionAssessmentDTO::id).containsExactly(textSubmission.getId());
        // The client needs the exam information to check if results are published yet: TextExerciseResponseDTO flattens this to examId()/examPublishResultsDate().
        assertThat(participation.exercise()).isNotNull();
        assertThat(participation.exercise().examId()).as("exam id is exposed so the client can resolve the exam").isNotNull();
        assertThat(participation.exercise().exerciseGroup()).as("the nested exam shape is exposed so the client can detect exam mode").isNotNull();
        assertThat(participation.exercise().exerciseGroup().exam()).as("the nested exam reference is exposed").isNotNull();
        assertThat(participation.exercise().exerciseGroup().exam().examMode()).as("exam mode is exposed for the text editor")
                .isEqualTo(de.tum.cit.aet.artemis.exam.domain.ExamMode.PRACTICE);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getDataForTextEditor_secondCorrection_oneResult() throws Exception {
        Exam exam = examUtilService.addExamWithExerciseGroup(course, true);
        exam.setVisibleDate(now().minusHours(3));
        exam.setStartDate(now().minusHours(2));
        exam.setEndDate(now().minusHours(1));
        exam.setPublishResultsDate(now().minusMinutes(30));
        exam.setNumberOfCorrectionRoundsInExam(2);

        ExerciseGroup exerciseGroup = exam.getExerciseGroups().getFirst();
        TextExercise textExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup);
        exerciseGroup.addExercise(textExercise);
        exerciseGroupRepository.save(exerciseGroup);
        textExercise = exerciseRepository.save(textExercise);

        examTestRepository.save(exam);

        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        // second correction round
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor2");

        var participation = request.get("/api/text/text-editor/" + textSubmission.getParticipation().getId(), HttpStatus.OK, TextParticipationDTO.class);

        assertThat(participation).isNotNull();
        assertThat(participation.submissions()).extracting(TextSubmissionAssessmentDTO::id).containsExactly(textSubmission.getId());
        var submission = participation.submissions().getLast();
        assertThat(submission.results()).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getDataForTextEditor_studentHidden() throws Exception {
        exerciseUtilService.updateAssessmentDueDate(textExercise.getId(), null);
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");

        TextParticipationDTO participation = request.get("/api/text/participations/" + textSubmission.getParticipation().getId() + "/text-editor/for-staff", HttpStatus.OK,
                TextParticipationDTO.class);

        assertThat(participation).as("participation found").isNotNull();
        assertThat(participation.submissions().getLast().results().getFirst()).as("result found").isNotNull();
        assertThat(participation.student()).as("student of participation is hidden").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getDataForTextEditor_submissionWithoutResult() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmission(textExercise, textSubmission, TEST_PREFIX + "student1");
        request.get("/api/text/participations/" + textSubmission.getParticipation().getId() + "/text-editor/for-staff", HttpStatus.OK, TextParticipationDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getDataForTextEditor_beforeAssessmentDueDate_noResult() throws Exception {
        exerciseUtilService.updateAssessmentDueDate(textExercise.getId(), now().plusDays(1));

        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");

        TextParticipationDTO participation = request.get("/api/text/text-editor/" + textSubmission.getParticipation().getId(), HttpStatus.OK, TextParticipationDTO.class);

        assertThat(
                participation.submissions().stream().flatMap(submission -> submission.results() == null ? java.util.stream.Stream.empty() : submission.results().stream()).toList())
                .isEmpty();
        assertThat(participation.submissions()).hasSize(1);
        // No results before the assessment due date: TextSubmissionAssessmentDTO.results() is null (empty lists are dropped by @JsonInclude(NON_EMPTY)).
        assertThat(participation.submissions().getLast().results()).isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getDataForTextEditor_beforeAssessmentDueDate_athenaResults() throws Exception {
        exerciseUtilService.updateAssessmentDueDate(textExercise.getId(), now().plusDays(1));

        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithAthenaResult(textExercise, textSubmission, TEST_PREFIX + "student1");

        TextParticipationDTO participation = request.get("/api/text/text-editor/" + textSubmission.getParticipation().getId(), HttpStatus.OK, TextParticipationDTO.class);

        assertThat(participation.submissions().stream().flatMap(submission -> submission.results().stream()).toList()).hasSize(1);
        assertThat(participation.submissions()).hasSize(1);
        assertThat(participation.submissions().getLast().results()).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getDataForTextEditor_beforeAssessmentDueDate_athenaAndManualResults() throws Exception {
        exerciseUtilService.updateAssessmentDueDate(textExercise.getId(), now().plusDays(1));

        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithAthenaResult(textExercise, textSubmission, TEST_PREFIX + "student1");
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");

        TextParticipationDTO participation = request.get("/api/text/text-editor/" + textSubmission.getParticipation().getId(), HttpStatus.OK, TextParticipationDTO.class);

        assertThat(participation.submissions().stream().flatMap(submission -> submission.results().stream()).toList()).hasSize(1);
        assertThat(participation.submissions()).hasSize(1);
        assertThat(participation.submissions().getLast().results()).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getDataForTextEditor_afterAssessmentDueDate_athenaAndManualResults() throws Exception {
        assessmentDueDatePassed();

        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithAthenaResult(textExercise, textSubmission, TEST_PREFIX + "student1");
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");

        TextParticipationDTO participation = request.get("/api/text/text-editor/" + textSubmission.getParticipation().getId(), HttpStatus.OK, TextParticipationDTO.class);

        assertThat(participation.submissions()).hasSize(1);
        assertThat(participation.submissions().getLast().results()).hasSize(2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getDataForTextEditor_asTutor_beforeAssessmentDueDate_athenaAndManualResults() throws Exception {
        exerciseUtilService.updateAssessmentDueDate(textExercise.getId(), now().plusDays(1));

        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithAthenaResult(textExercise, textSubmission, TEST_PREFIX + "student1");
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");

        TextParticipationDTO participation = request.get("/api/text/participations/" + textSubmission.getParticipation().getId() + "/text-editor/for-staff", HttpStatus.OK,
                TextParticipationDTO.class);

        assertThat(participation.submissions()).hasSize(1);
        assertThat(participation.submissions().getLast().results()).hasSize(2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getDataForTextEditor_asTutor_afterAssessmentDueDate_athenaAndManualResults() throws Exception {
        assessmentDueDatePassed();

        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithAthenaResult(textExercise, textSubmission, TEST_PREFIX + "student1");
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");

        TextParticipationDTO participation = request.get("/api/text/participations/" + textSubmission.getParticipation().getId() + "/text-editor/for-staff", HttpStatus.OK,
                TextParticipationDTO.class);
        assertThat(participation.submissions()).hasSize(1);
        assertThat(participation.submissions().getLast().results()).hasSize(2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void instructorTrainingReadRemainsMaskedAndManagementReadReturnsFullBundle() throws Exception {
        var example = participationUtilService.addExampleSubmission(participationUtilService.generateExampleSubmission("First sentence. Second sentence.", textExercise, true));
        participationUtilService.addResultToSubmission(example.getSubmission(), AssessmentType.MANUAL, textExercise.getId());
        String url = "/api/text/exercises/" + textExercise.getId() + "/submissions/" + example.getSubmission().getId() + "/example-result";
        var training = request.get(url, HttpStatus.OK, TextExampleResultDTO.class);
        assertThat(training.id()).isNull();
        assertThat(training.submission().text()).isEqualTo("First sentence. Second sentence.");
        assertThat(training.submission().blocks()).hasSize(2);
        var storedResult = resultRepository.findByIdWithEagerFeedbacksElseThrow(resultRepository.findDistinctBySubmissionId(example.getSubmission().getId()).orElseThrow().getId());
        storedResult.addFeedbacks(
                List.of(new Feedback().type(FeedbackType.MANUAL).reference(training.submission().blocks().getFirst().id()).credits(2.0).detailText("private solution"),
                        new Feedback().type(FeedbackType.MANUAL_UNREFERENCED).credits(1.0).detailText("general solution")));
        resultRepository.save(storedResult);
        training = request.get(url, HttpStatus.OK, TextExampleResultDTO.class);
        assertThat(training.id()).isNull();
        assertThat(training.feedbacks()).singleElement().satisfies(feedback -> {
            assertThat(feedback.id()).isNotNull();
            assertThat(feedback.reference()).isNotBlank();
            assertThat(feedback.type()).isEqualTo(FeedbackType.MANUAL);
            assertThat(feedback.credits()).isNull();
            assertThat(feedback.detailText()).isNull();
        });
        var management = request.get(url + "/for-editor", HttpStatus.OK, TextExampleResultDTO.class);
        assertThat(management.id()).isNotNull();
        assertThat(management.submission()).isEqualTo(training.submission());
        assertThat(management.feedbacks()).extracting(FeedbackDTO::detailText).containsExactlyInAnyOrder("private solution", "general solution");
        assertThat(management.feedbacks()).extracting(FeedbackDTO::credits).containsExactlyInAnyOrder(2.0, 1.0);
        var user = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        userUtilService.unenrollUserFromCourseByRole(user, textExercise.getCourseViaExerciseGroupOrCourseMember(), CourseRole.INSTRUCTOR);
        userUtilService.enrollUserInCourse(user, textExercise.getCourseViaExerciseGroupOrCourseMember(), CourseRole.TEACHING_ASSISTANT);
        request.get(url + "/for-editor", HttpStatus.FORBIDDEN, TextExampleResultDTO.class);
        request.get(url, HttpStatus.OK, TextExampleResultDTO.class);
        example = exampleParticipationRepository.findByIdWithEagerResultAndFeedbackElseThrow(example.getId());
        example.setUsedForTutorial(false);
        exampleParticipationRepository.save(example);
        var nonTutorial = request.get(url, HttpStatus.OK, TextExampleResultDTO.class);
        assertThat(nonTutorial.id()).isEqualTo(management.id());
        assertThat(nonTutorial.feedbacks()).extracting(FeedbackDTO::detailText).containsExactlyInAnyOrder("private solution", "general solution");

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void bothExampleResultAudiencesPreserveNullWithoutCreatingAnAssessment() throws Exception {
        var example = participationUtilService.addExampleSubmission(participationUtilService.generateExampleSubmission("Unassessed example.", textExercise, true));
        long count = resultRepository.count();
        String url = "/api/text/exercises/" + textExercise.getId() + "/submissions/" + example.getSubmission().getId() + "/example-result";
        assertThat(request.getNullable(url, HttpStatus.OK, TextExampleResultDTO.class)).isNull();
        assertThat(request.getNullable(url + "/for-editor", HttpStatus.OK, TextExampleResultDTO.class)).isNull();
        assertThat(resultRepository.count()).isEqualTo(count);
    }

    private void getExampleResultForTutor(HttpStatus expectedStatus) throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "instructor1");
        final var exampleSubmission = ParticipationFactory.generateExampleSubmission(textSubmission, textExercise, true);
        participationUtilService.addExampleSubmission(exampleSubmission);

        TextExampleResultDTO result = request.getNullable("/api/text/exercises/" + textExercise.getId() + "/submissions/" + textSubmission.getId() + "/example-result",
                expectedStatus, TextExampleResultDTO.class);

        if (expectedStatus == HttpStatus.OK) {
            assertThat(result).isNotNull();
            assertThat(result.id()).isNull();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getExampleResultForTutor_unknownExerciseId() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "instructor1");
        final var exampleSubmission = ParticipationFactory.generateExampleSubmission(textSubmission, textExercise, true);
        participationUtilService.addExampleSubmission(exampleSubmission);
        long randomId = 23454;
        ResultDTO result = request.get("/api/text/exercises/" + randomId + "/submissions/" + textSubmission.getId() + "/example-result", HttpStatus.FORBIDDEN, ResultDTO.class);

        assertThat(result).as("result found").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getExampleResultForTutorAsStudent() throws Exception {
        getExampleResultForTutor(HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getExampleResultForTutorAsTutor() throws Exception {
        // TODO: somehow this test fails in IntelliJ but passes when executed on the command line?!?
        getExampleResultForTutor(HttpStatus.OK);
    }

    private void cancelAssessment(HttpStatus expectedStatus) throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        participationUtilService.addSampleFeedbackToResults(textSubmission.getLatestResult());
        request.postWithoutLocation("/api/text/participations/" + textSubmission.getParticipation().getId() + "/submissions/" + textSubmission.getId() + "/cancel-assessment", null,
                expectedStatus, null);
    }

    /**
     * An Athena result is created after the tutor's assessment and therefore has a higher id, but it is not a correction
     * round and carries no assessor. Cancelling used to resolve the submission's "latest" result by id, hit that Athena
     * result, and fail before releasing anything, so the tutor's lock survived (issue #13396).
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void cancelAssessmentReleasesTheTutorsLockEvenWhenAnAthenaResultIsNewer() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        final long tutorResultId = textSubmission.getLatestResult().getId();
        // Saved last, so it holds the highest id of the submission.
        final long athenaResultId = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC_ATHENA, now(), textSubmission).getId();
        assertThat(athenaResultId).as("setup: the Athena result is the newest by id").isGreaterThan(tutorResultId);

        request.postWithoutLocation("/api/text/participations/" + textSubmission.getParticipation().getId() + "/submissions/" + textSubmission.getId() + "/cancel-assessment", null,
                HttpStatus.OK, null);

        // Deleting an entry of an @OrderColumn list leaves a null hole behind, which getResultForCorrectionRound also
        // documents, so the raw list is filtered before comparing ids.
        var remainingResults = textSubmissionRepository.findWithEagerResultsAndFeedbackAndTextBlocksById(textSubmission.getId()).orElseThrow().getResults();
        var remainingResultIds = remainingResults.stream().filter(Objects::nonNull).map(Result::getId).toList();
        assertThat(remainingResultIds).as("the tutor's assessment is released and the Athena result is kept").containsExactly(athenaResultId);
    }

    /**
     * Naming a result explicitly must not reach a correction round that is already submitted. Without a result id only
     * the newest manual result is ever released, so an id is the only way to reach an older finished round, and
     * deleting a finished result requires an instructor through the dedicated endpoints.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void cancelAssessmentRejectsAFinishedCorrectionRoundNamedByResultId() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        final Result finishedResult = textSubmission.getLatestResult();
        assertThat(finishedResult.getCompletionDate()).as("setup: the assessment is submitted").isNotNull();

        request.postWithoutLocation("/api/text/participations/" + textSubmission.getParticipation().getId() + "/submissions/" + textSubmission.getId()
                + "/cancel-assessment?resultId=" + finishedResult.getId(), null, HttpStatus.BAD_REQUEST, null);

        var remainingResults = textSubmissionRepository.findWithEagerResultsAndFeedbackAndTextBlocksById(textSubmission.getId()).orElseThrow().getResults();
        assertThat(remainingResults.stream().filter(Objects::nonNull).map(Result::getId)).as("the submitted assessment is untouched").containsExactly(finishedResult.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void cancelOwnAssessmentAsStudent() throws Exception {
        cancelAssessment(HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void cancelOwnAssessmentAsTutor() throws Exception {
        cancelAssessment(HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void cancelAssessmentOfOtherTutorAsTutor() throws Exception {
        cancelAssessment(HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void cancelAssessmentOfOtherTutorAsInstructor() throws Exception {
        cancelAssessment(HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void cancelAssessment_wrongSubmissionId() throws Exception {
        request.post("/api/text/participations/1/submissions/" + 1000000000 + "/cancel-assessment", null, HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void testOverrideAssessment_saveOtherTutorForbidden() throws Exception {
        overrideAssessment(TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", HttpStatus.FORBIDDEN, "false", true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testOverrideAssessment_saveInstructorPossible() throws Exception {
        overrideAssessment(TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", HttpStatus.OK, "false", true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testOverrideAssessment_saveSameTutorPossible() throws Exception {
        overrideAssessment(TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", HttpStatus.OK, "false", true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void testOverrideAssessment_submitOtherTutorForbidden() throws Exception {
        overrideAssessment(TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", HttpStatus.FORBIDDEN, "true", true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testOverrideAssessment_submitInstructorPossible() throws Exception {
        overrideAssessment(TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", HttpStatus.OK, "true", true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testOverrideAssessment_submitSameTutorPossible() throws Exception {
        overrideAssessment(TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", HttpStatus.OK, "true", true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void testOverrideAssessment_saveOtherTutorAfterAssessmentDueDateForbidden() throws Exception {
        assessmentDueDatePassed();
        overrideAssessment(TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", HttpStatus.FORBIDDEN, "false", true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testOverrideAssessment_saveInstructorAfterAssessmentDueDatePossible() throws Exception {
        assessmentDueDatePassed();
        overrideAssessment(TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", HttpStatus.OK, "false", true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testOverrideAssessment_saveSameTutorAfterAssessmentDueDateForbidden() throws Exception {
        assessmentDueDatePassed();
        overrideAssessment(TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", HttpStatus.FORBIDDEN, "false", true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testOverrideAssessment_saveSameTutorAfterAssessmentDueDatePossible() throws Exception {
        assessmentDueDatePassed();
        // should be possible because the original result was not yet submitted
        overrideAssessment(TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", HttpStatus.OK, "false", false);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void testOverrideAssessment_submitOtherTutorAfterAssessmentDueDateForbidden() throws Exception {
        assessmentDueDatePassed();
        overrideAssessment(TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", HttpStatus.FORBIDDEN, "true", true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testOverrideAssessment_submitInstructorAfterAssessmentDueDatePossible() throws Exception {
        assessmentDueDatePassed();
        overrideAssessment(TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", HttpStatus.OK, "true", true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testOverrideAssessment_submitSameTutorAfterAssessmentDueDateForbidden() throws Exception {
        assessmentDueDatePassed();
        overrideAssessment(TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", HttpStatus.FORBIDDEN, "true", true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testOverrideAssessment_submitSameTutorAfterAssessmentDueDatePossible() throws Exception {
        assessmentDueDatePassed();
        // should be possible because the original result was not yet submitted
        overrideAssessment(TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", HttpStatus.OK, "true", false);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSubmitAssessment_IncludedCompletelyWithBonusPointsExercise() throws Exception {
        // setting up exercise
        textExercise.setIncludedInOverallScore(IncludedInOverallScore.INCLUDED_COMPLETELY);
        textExercise.setMaxPoints(10.0);
        textExercise.setBonusPoints(10.0);
        exerciseRepository.save(textExercise);

        // setting up student submission
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textExerciseUtilService.saveTextSubmission(textExercise, textSubmission, TEST_PREFIX + "student1");
        // ending exercise
        exerciseDueDatePassed();

        // getting submission from db
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        TextSubmissionWithoutAssessmentDTO submissionWithoutAssessment = request.postWithoutBody(
                "/api/text/exercises/" + textExercise.getId() + "/text-submission-without-assessment/lock", HttpStatus.OK, TextSubmissionWithoutAssessmentDTO.class, params);

        List<Feedback> feedbacks = new ArrayList<>();
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 0.0, 0L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, -1.0, 0L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 1.0, 0L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 5.0, 50L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 5.0, 100L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 5.0, 150L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 5.0, 200L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 5.0, 200L);

        CourseAssessmentDashboardDTO dashboard = request.get("/api/course/courses/" + textExercise.getCourseViaExerciseGroupOrCourseMember().getId() + "/for-assessment-dashboard",
                HttpStatus.OK, CourseAssessmentDashboardDTO.class);
        CourseAssessmentDashboardDTO.AssessmentExerciseDTO exercise = dashboard.exercises().iterator().next();
        assertThat(exercise.numberOfAssessmentsOfCorrectionRounds()).hasSize(1);
        assertThat(exercise.numberOfAssessmentsOfCorrectionRounds().getFirst().inTime()).isEqualTo(1L);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSubmitAssessment_IncludedCompletelyWithoutBonusPointsExercise() throws Exception {
        // setting up exercise
        textExercise.setIncludedInOverallScore(IncludedInOverallScore.INCLUDED_COMPLETELY);
        textExercise.setMaxPoints(10.0);
        textExercise.setBonusPoints(0.0);
        exerciseRepository.save(textExercise);

        // setting up student submission
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textExerciseUtilService.saveTextSubmission(textExercise, textSubmission, TEST_PREFIX + "student1");
        // ending exercise
        exerciseDueDatePassed();

        // getting submission from db
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        TextSubmissionWithoutAssessmentDTO submissionWithoutAssessment = request.postWithoutBody(
                "/api/text/exercises/" + textExercise.getId() + "/text-submission-without-assessment/lock", HttpStatus.OK, TextSubmissionWithoutAssessmentDTO.class, params);

        List<Feedback> feedbacks = new ArrayList<>();
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 0.0, 0L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, -1.0, 0L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 1.0, 0L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 5.0, 50L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 5.0, 100L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 5.0, 100L);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSubmitAssessment_IncludedAsBonusExercise() throws Exception {
        // setting up exercise
        textExercise.setIncludedInOverallScore(IncludedInOverallScore.INCLUDED_AS_BONUS);
        textExercise.setMaxPoints(10.0);
        textExercise.setBonusPoints(0.0);
        exerciseRepository.save(textExercise);

        // setting up student submission
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textExerciseUtilService.saveTextSubmission(textExercise, textSubmission, TEST_PREFIX + "student1");
        // ending exercise
        exerciseDueDatePassed();

        // getting submission from db
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        TextSubmissionWithoutAssessmentDTO submissionWithoutAssessment = request.postWithoutBody(
                "/api/text/exercises/" + textExercise.getId() + "/text-submission-without-assessment/lock", HttpStatus.OK, TextSubmissionWithoutAssessmentDTO.class, params);

        List<Feedback> feedbacks = new ArrayList<>();
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 0.0, 0L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, -1.0, 0L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 1.0, 0L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 5.0, 50L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 5.0, 100L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 5.0, 100L);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSubmitAssessment_NotIncludedExercise() throws Exception {
        // setting up exercise
        textExercise.setIncludedInOverallScore(IncludedInOverallScore.NOT_INCLUDED);
        textExercise.setMaxPoints(10.0);
        textExercise.setBonusPoints(0.0);
        exerciseRepository.save(textExercise);

        // setting up student submission
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textExerciseUtilService.saveTextSubmission(textExercise, textSubmission, TEST_PREFIX + "student1");
        // ending exercise
        exerciseDueDatePassed();

        // getting submission from db
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        TextSubmissionWithoutAssessmentDTO submissionWithoutAssessment = request.postWithoutBody(
                "/api/text/exercises/" + textExercise.getId() + "/text-submission-without-assessment/lock", HttpStatus.OK, TextSubmissionWithoutAssessmentDTO.class, params);

        List<Feedback> feedbacks = new ArrayList<>();
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 0.0, 0L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, -1.0, 0L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 1.0, 0L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 5.0, 50L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 5.0, 100L);
        addAssessmentFeedbackAndCheckScore(submissionWithoutAssessment, feedbacks, 5.0, 100L);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSubmitAssessment_withResultOver100Percent() throws Exception {
        textExercise = (TextExercise) exerciseUtilService.addMaxScoreAndBonusPointsToExercise(textExercise);
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textExerciseUtilService.saveTextSubmission(textExercise, textSubmission, TEST_PREFIX + "student1");
        exerciseDueDatePassed();

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();

        TextSubmissionWithoutAssessmentDTO submissionWithoutAssessment = request.postWithoutBody(
                "/api/text/exercises/" + textExercise.getId() + "/text-submission-without-assessment/lock", HttpStatus.OK, TextSubmissionWithoutAssessmentDTO.class, params);

        List<Feedback> feedbacks = new ArrayList<>();
        feedbacks.add(new Feedback().credits(80.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 1")
                .reference(TextExerciseFactory.generateTextBlock(0, 5, "test1").getId()));
        feedbacks.add(new Feedback().credits(25.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 2")
                .reference(TextExerciseFactory.generateTextBlock(0, 5, "test2").getId()));

        // Check that result is over 100% -> 105
        ResultDTO response = request.postWithResponseBody(
                "/api/text/participations/" + participationId(submissionWithoutAssessment) + "/results/" + latestResultId(submissionWithoutAssessment) + "/submit-text-assessment",
                new TextAssessmentDTO(feedbacks.stream().map(FeedbackDTO::of).toList(), null, null), ResultDTO.class, HttpStatus.OK);

        assertThat(response.score()).isEqualTo(105);

        feedbacks.add(new Feedback().credits(20.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 3")
                .reference(TextExerciseFactory.generateTextBlock(0, 5, "test3").getId()));

        // Check that result is capped to maximum of maxScore + bonus points -> 110
        response = request.postWithResponseBody(
                "/api/text/participations/" + participationId(submissionWithoutAssessment) + "/results/" + latestResultId(submissionWithoutAssessment) + "/submit-text-assessment",
                new TextAssessmentDTO(feedbacks.stream().map(FeedbackDTO::of).toList(), null, null), ResultDTO.class, HttpStatus.OK);

        assertThat(response.score()).isEqualTo(110, Offset.offset(0.0001));
    }

    private void exerciseDueDatePassed() {
        exerciseUtilService.updateExerciseDueDate(textExercise.getId(), now().minusHours(2));
    }

    private void assessmentDueDatePassed() {
        exerciseUtilService.updateAssessmentDueDate(textExercise.getId(), now().minusSeconds(10));
    }

    private void overrideAssessment(String student, String originalAssessor, HttpStatus httpStatus, String submit, boolean originalAssessmentSubmitted) throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Test123", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, student, originalAssessor);
        textSubmission.getLatestResult().setCompletionDate(originalAssessmentSubmitted ? now() : null);
        resultRepository.save(textSubmission.getLatestResult());
        var params = new LinkedMultiValueMap<String, String>();
        params.add("submit", submit);
        List<Feedback> feedbacks = ParticipationFactory.generateFeedback();
        var path = "/api/text/participations/" + textSubmission.getParticipation().getId() + "/results/" + textSubmission.getLatestResult().getId() + "/text-assessment";
        var body = new TextAssessmentDTO(feedbacks.stream().map(FeedbackDTO::of).toList(), null, null);
        if (submit.equals("true")) {
            path = "/api/text/participations/" + textSubmission.getParticipation().getId() + "/results/" + textSubmission.getLatestResult().getId() + "/submit-text-assessment";
            request.postWithResponseBody(path, body, ResultDTO.class, httpStatus);
        }
        else {
            request.putWithResponseBodyAndParams(path, body, ResultDTO.class, httpStatus, params);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTextBlocksAreConsistentWhenOpeningSameAssessmentTwiceWithAthenaEnabled() throws Exception {
        var athenaConfig = new CourseAthenaConfig();
        athenaConfig.setCourse(course);
        athenaConfig.setGradingFeedbackEnabled(true);
        courseUtilService.saveWithAthenaConfig(course, athenaConfig);
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("This is Part 1, and this is Part 2. There is also Part 3.", Language.ENGLISH, true);
        textExerciseUtilService.saveTextSubmission(textExercise, textSubmission, TEST_PREFIX + "student1");
        exerciseDueDatePassed();

        var blocks = Set.of(new TextBlock().startIndex(0).endIndex(15).automatic(), new TextBlock().startIndex(16).endIndex(35).automatic(),
                new TextBlock().startIndex(36).endIndex(57).automatic());
        textExerciseUtilService.addAndSaveTextBlocksToTextSubmission(blocks, textSubmission);

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();

        TextSubmissionWithoutAssessmentDTO submission1stRequest = request.postWithoutBody(
                "/api/text/exercises/" + textExercise.getId() + "/text-submission-without-assessment/lock", HttpStatus.OK, TextSubmissionWithoutAssessmentDTO.class, params);

        List<TextBlockDTO> blocksFrom1stRequest = blocksOf(submission1stRequest);
        final Set<TextBlockDTO> expectedBlockDTOs = blocks.stream().map(TextBlockDTO::of).collect(Collectors.toSet());
        assertThat(blocksFrom1stRequest).containsExactlyInAnyOrderElementsOf(expectedBlockDTOs);

        final TextAssessmentDTO textAssessmentDTO = new TextAssessmentDTO(
                List.of(FeedbackDTO.of(new Feedback().detailText("Test").credits(1d).reference(blocksFrom1stRequest.iterator().next().id()).type(FeedbackType.MANUAL))),
                new HashSet<>(blocksFrom1stRequest), null);
        request.postWithResponseBody(
                "/api/text/participations/" + participationId(submission1stRequest) + "/results/" + latestResultId(submission1stRequest) + "/submit-text-assessment",
                textAssessmentDTO, ResultDTO.class, HttpStatus.OK);

        TextParticipationDTO participation2ndRequest = request.postWithoutBody("/api/text/text-submissions/" + textSubmission.getId() + "/lock", HttpStatus.OK,
                TextParticipationDTO.class, params);
        var submission2ndRequest = participation2ndRequest.submissions().getLast();
        List<TextBlockDTO> blocksFrom2ndRequest = submission2ndRequest.blocks();
        assertThat(blocksFrom2ndRequest).containsExactlyInAnyOrderElementsOf(expectedBlockDTOs);
    }

    @NonNull
    private List<TextSubmission> prepareTextSubmissionsWithFeedbackForAutomaticFeedback() {
        TextSubmission textSubmission1 = ParticipationFactory.generateTextSubmission("This is Part 1, and this is Part 2. There is also Part 3.", Language.ENGLISH, true);
        TextSubmission textSubmission2 = ParticipationFactory.generateTextSubmission("This is another Submission.", Language.ENGLISH, true);
        textExerciseUtilService.saveTextSubmission(textExercise, textSubmission1, TEST_PREFIX + "student1");
        textExerciseUtilService.saveTextSubmission(textExercise, textSubmission2, TEST_PREFIX + "student2");
        exerciseDueDatePassed();

        final Set<TextBlock> textBlocksSubmission1 = Set.of(new TextBlock().startIndex(0).endIndex(15).automatic(), new TextBlock().startIndex(16).endIndex(35).automatic(),
                new TextBlock().startIndex(36).endIndex(57).automatic());
        final TextBlock textBlockSubmission2 = new TextBlock().startIndex(0).endIndex(27).automatic();
        for (TextBlock textBlock : textBlocksSubmission1) {
            textBlock.computeId();
        }
        textBlockSubmission2.computeId();

        textSubmission1 = textExerciseUtilService.addAndSaveTextBlocksToTextSubmission(textBlocksSubmission1, textSubmission1);
        textSubmission2 = textExerciseUtilService.addAndSaveTextBlocksToTextSubmission(Set.of(textBlockSubmission2), textSubmission2);

        final Feedback feedback = new Feedback().detailText("Foo Bar.").credits(2d).reference(textBlockSubmission2.getId());
        textSubmission2 = textExerciseUtilService.addTextSubmissionWithResultAndAssessorAndFeedbacks(textExercise, textSubmission2, TEST_PREFIX + "student2",
                TEST_PREFIX + "tutor1", List.of(feedback));

        // refetch the database objects to avoid lazy exceptions
        textSubmission1 = textSubmissionRepository.findWithEagerResultsAndFeedbackAndTextBlocksById(textSubmission1.getId()).orElseThrow();
        textSubmission2 = textSubmissionRepository.findWithEagerResultsAndFeedbackAndTextBlocksById(textSubmission2.getId()).orElseThrow();
        return asList(textSubmission1, textSubmission2);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @EnumSource(value = AssessmentType.class, names = { "SEMI_AUTOMATIC", "MANUAL" })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void multipleCorrectionRoundsForExam(AssessmentType assessmentType) throws Exception {
        // Setup exam with 2 correction rounds and a text exercise
        ExerciseGroup exerciseGroup1 = new ExerciseGroup();
        Exam exam = examUtilService.addExam(textExercise.getCourseViaExerciseGroupOrCourseMember());
        exam.setNumberOfCorrectionRoundsInExam(2);
        exam.addExerciseGroup(exerciseGroup1);
        exam.setVisibleDate(now().minusHours(3));
        exam.setStartDate(now().minusHours(2));
        exam.setEndDate(now().minusHours(1));
        exam = examTestRepository.save(exam);

        Exam examWithExerciseGroups = examTestRepository.findWithExerciseGroupsAndExercisesById(exam.getId()).orElseThrow();
        exerciseGroup1 = examWithExerciseGroups.getExerciseGroups().getFirst();
        TextExercise exercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup1);
        exercise.setAssessmentType(assessmentType);
        exercise = exerciseRepository.save(exercise);
        exerciseGroup1.addExercise(exercise);

        // add student submission
        var studentParticipation = new StudentParticipation();
        studentParticipation.setExercise(exercise);
        studentParticipation.setParticipant(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        studentParticipation = studentParticipationRepository.save(studentParticipation);
        var submission = ParticipationFactory.generateTextSubmission("Text", Language.ENGLISH, true);
        submission.setParticipation(studentParticipation);
        submission = textSubmissionRepository.save(submission);

        var testRunSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(exercise,
                ParticipationFactory.generateTextSubmission("Exam test run", Language.ENGLISH, true), TEST_PREFIX + "student2", TEST_PREFIX + "tutor1");
        var testRunParticipation = (StudentParticipation) testRunSubmission.getParticipation();
        testRunParticipation.setTestRun(true);
        studentParticipationRepository.save(testRunParticipation);
        var assessedParticipationId = studentParticipation.getId();

        // verify setup
        assertThat(exam.getNumberOfCorrectionRoundsInExam()).isEqualTo(2);
        assertThat(exam.getEndDate()).isBefore(now());
        var optionalFetchedExercise = exerciseRepository.findWithEagerStudentParticipationsStudentAndSubmissionsById(exercise.getId());
        assertThat(optionalFetchedExercise).isPresent();
        final var exerciseWithParticipation = optionalFetchedExercise.get();
        studentParticipation = exerciseWithParticipation.getStudentParticipations().stream().filter(participation -> !participation.isTestRun()).findFirst().orElseThrow();

        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        // check properties set
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("withExerciseGroups", "true");
        ExamWithExerciseGroupsDTO examReturned = request.get("/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + exam.getId(), HttpStatus.OK,
                ExamWithExerciseGroupsDTO.class, params);
        examReturned.exerciseGroups().getFirst().exercises().forEach(exerciseExamReturned -> {
            assertThat(exerciseExamReturned.numberOfParticipations()).isNotNull();
            assertThat(exerciseExamReturned.numberOfParticipations()).isEqualTo(1);
        });
        userUtilService.changeUser(TEST_PREFIX + "tutor1");

        // request to manually assess latest submission (correction round: 0)
        params = new LinkedMultiValueMap<>();
        params.add("correction-round", "0");
        // Athena requests are ok
        TextSubmissionWithoutAssessmentDTO submissionWithoutFirstAssessment = request.postWithoutBody(
                "/api/text/exercises/" + exerciseWithParticipation.getId() + "/text-submission-without-assessment/lock", HttpStatus.OK, TextSubmissionWithoutAssessmentDTO.class,
                params);
        // verify that no new submission was created
        assertThat(submissionId(submissionWithoutFirstAssessment)).isEqualTo(submission.getId());
        // verify that the lock has been set
        assertThat(latestResult(submissionWithoutFirstAssessment)).isNotNull();
        assertThat(latestResult(submissionWithoutFirstAssessment).assessor().login()).isEqualTo(TEST_PREFIX + "tutor1");
        assertThat(latestResult(submissionWithoutFirstAssessment).assessmentType()).isEqualTo(AssessmentType.MANUAL);

        // make sure that new result correctly appears inside the continue box
        LinkedMultiValueMap<String, String> paramsGetAssessedCR1Tutor1 = new LinkedMultiValueMap<>();
        paramsGetAssessedCR1Tutor1.add("correction-round", "0");
        var assessedSubmissionList = request.getList("/api/text/exercises/" + exerciseWithParticipation.getId() + "/text-submissions/assessed-by-me", HttpStatus.OK,
                TextSubmissionResponseDTO.class, paramsGetAssessedCR1Tutor1);

        assertThat(assessedSubmissionList).hasSize(1);
        assertThat(assessedSubmissionList.getFirst().id()).isEqualTo(submissionId(submissionWithoutFirstAssessment));
        // result for correction round 0 corresponds to the locked latest result of the submission
        assertThat(assessedSubmissionList.getFirst().results()).extracting(ResultDTO::id).contains(latestResultId(submissionWithoutFirstAssessment));

        // assess submission and submit
        List<Feedback> feedbacks = ParticipationFactory.generateFeedback().stream().peek(feedback -> feedback.setDetailText("Good work here"))
                .collect(Collectors.toCollection(ArrayList::new));
        TextAssessmentDTO textAssessmentDTO = new TextAssessmentDTO(feedbacks.stream().map(FeedbackDTO::of).toList(), null, null);
        ResultDTO firstSubmittedManualResult = request.postWithResponseBody("/api/text/participations/" + participationId(submissionWithoutFirstAssessment) + "/results/"
                + latestResultId(submissionWithoutFirstAssessment) + "/submit-text-assessment", textAssessmentDTO, ResultDTO.class, HttpStatus.OK);

        // make sure that new result correctly appears after the assessment for first correction round
        assessedSubmissionList = request.getList("/api/text/exercises/" + exerciseWithParticipation.getId() + "/text-submissions/assessed-by-me", HttpStatus.OK,
                TextSubmissionResponseDTO.class, paramsGetAssessedCR1Tutor1);

        assertThat(assessedSubmissionList).hasSize(1);
        assertThat(assessedSubmissionList.getFirst().id()).isEqualTo(submissionId(submissionWithoutFirstAssessment));
        assertThat(assessedSubmissionList.getFirst().results()).isNotEmpty();
        assertThat(firstSubmittedManualResult.assessor().login()).isEqualTo(TEST_PREFIX + "tutor1");

        // verify that the result contains the relationship
        assertThat(firstSubmittedManualResult).isNotNull();
        assertThat(firstSubmittedManualResult.participation().id()).isEqualTo(studentParticipation.getId());

        // verify that the relationship between student participation,
        var databaseRelationshipStateOfResultsOverParticipation = studentParticipationRepository.findWithEagerSubmissionsAndResultsAssessorsById(studentParticipation.getId());
        assertThat(databaseRelationshipStateOfResultsOverParticipation).isPresent();
        var fetchedParticipation = databaseRelationshipStateOfResultsOverParticipation.get();

        assertThat(fetchedParticipation.getSubmissions()).hasSize(1);
        assertThat(fetchedParticipation.findLatestSubmission().map(Submission::getId)).contains(submissionId(submissionWithoutFirstAssessment));
        assertThat(fetchedParticipation.findLatestResult().getId()).isEqualTo(firstSubmittedManualResult.id());

        var databaseRelationshipStateOfResultsOverSubmission = studentParticipationRepository
                .findAllWithEagerSubmissionsAndEagerResultsAndEagerAssessorByExerciseId(exercise.getId());
        assertThat(databaseRelationshipStateOfResultsOverSubmission).extracting(StudentParticipation::getId).containsExactlyInAnyOrder(assessedParticipationId,
                testRunParticipation.getId());
        fetchedParticipation = databaseRelationshipStateOfResultsOverSubmission.stream().filter(participation -> participation.getId().equals(assessedParticipationId)).findFirst()
                .orElseThrow();
        assertThat(fetchedParticipation.getSubmissions()).hasSize(1);
        assertThat(fetchedParticipation.findLatestSubmission()).isPresent();
        // it should contain the lock for the manual result
        assertThat(fetchedParticipation.findLatestSubmission().orElseThrow().getResults()).hasSize(1);
        assertThat(fetchedParticipation.findLatestSubmission().orElseThrow().getLatestResult().getId()).isEqualTo(firstSubmittedManualResult.id());

        // SECOND ROUND OF CORRECTION

        userUtilService.changeUser(TEST_PREFIX + "tutor2");
        LinkedMultiValueMap<String, String> paramsSecondCorrection = new LinkedMultiValueMap<>();
        paramsSecondCorrection.add("correction-round", "1");

        final var submissionWithoutSecondAssessment = request.postWithoutBody(
                "/api/text/exercises/" + exerciseWithParticipation.getId() + "/text-submission-without-assessment/lock", HttpStatus.OK, TextSubmissionWithoutAssessmentDTO.class,
                paramsSecondCorrection);

        // verify that the submission is not new
        assertThat(submissionId(submissionWithoutSecondAssessment)).isEqualTo(submission.getId());
        // verify that the lock has been set
        assertThat(latestResult(submissionWithoutSecondAssessment)).isNotNull();
        assertThat(latestResult(submissionWithoutSecondAssessment).assessor().login()).isEqualTo(TEST_PREFIX + "tutor2");
        assertThat(latestResult(submissionWithoutSecondAssessment).assessmentType()).isEqualTo(AssessmentType.MANUAL);
        assertThat(latestResult(submissionWithoutSecondAssessment).feedbacks()).isNotEmpty();

        // verify that the relationship between student participation,
        databaseRelationshipStateOfResultsOverParticipation = studentParticipationRepository.findWithEagerSubmissionsAndResultsAssessorsById(studentParticipation.getId());
        assertThat(databaseRelationshipStateOfResultsOverParticipation).isPresent();
        fetchedParticipation = databaseRelationshipStateOfResultsOverParticipation.get();

        assertThat(fetchedParticipation.getSubmissions()).hasSize(1);
        assertThat(fetchedParticipation.findLatestSubmission().map(Submission::getId)).contains(submissionId(submissionWithoutSecondAssessment));
        assertThat(fetchedParticipation.findLatestSubmission().orElseThrow().getResults().stream().filter(x -> x.getCompletionDate() == null).findFirst().map(Result::getId))
                .contains(latestResultId(submissionWithoutSecondAssessment));

        databaseRelationshipStateOfResultsOverSubmission = studentParticipationRepository.findAllWithEagerSubmissionsAndEagerResultsAndEagerAssessorByExerciseId(exercise.getId());
        assertThat(databaseRelationshipStateOfResultsOverSubmission).extracting(StudentParticipation::getId).containsExactlyInAnyOrder(assessedParticipationId,
                testRunParticipation.getId());
        fetchedParticipation = databaseRelationshipStateOfResultsOverSubmission.stream().filter(participation -> participation.getId().equals(assessedParticipationId)).findFirst()
                .orElseThrow();
        assertThat(fetchedParticipation.getSubmissions()).hasSize(1);
        assertThat(fetchedParticipation.findLatestSubmission()).isPresent();
        assertThat(fetchedParticipation.findLatestSubmission().orElseThrow().getResults()).hasSize(2);
        assertThat(fetchedParticipation.findLatestSubmission().orElseThrow().getLatestResult().getId()).isEqualTo(latestResultId(submissionWithoutSecondAssessment));

        // build the updated feedback list from the locked result's feedbacks plus a new one
        List<FeedbackDTO> secondRoundFeedbacks = new ArrayList<>(latestResult(submissionWithoutSecondAssessment).feedbacks());
        Feedback secondCorrectionFeedback = new Feedback();
        secondCorrectionFeedback.setDetailText("asfd");
        secondCorrectionFeedback.setCredits(10.0);
        secondCorrectionFeedback.setPositive(true);
        secondRoundFeedbacks.add(FeedbackDTO.of(secondCorrectionFeedback));
        textAssessmentDTO = new TextAssessmentDTO(secondRoundFeedbacks, null, null);

        // assess submission and submit
        ResultDTO secondSubmittedManualResult = request.postWithResponseBody("/api/text/participations/" + participationId(submissionWithoutFirstAssessment) + "/results/"
                + latestResultId(submissionWithoutSecondAssessment) + "/submit-text-assessment", textAssessmentDTO, ResultDTO.class, HttpStatus.OK);
        assertThat(secondSubmittedManualResult).isNotNull();

        // check if feedback copy was set correctly
        assertThat(secondSubmittedManualResult.feedbacks()).isNotEmpty();

        // make sure that new result correctly appears after the assessment for second correction round
        LinkedMultiValueMap<String, String> paramsGetAssessedCR2 = new LinkedMultiValueMap<>();
        paramsGetAssessedCR2.add("correction-round", "1");
        assessedSubmissionList = request.getList("/api/text/exercises/" + exerciseWithParticipation.getId() + "/text-submissions/assessed-by-me", HttpStatus.OK,
                TextSubmissionResponseDTO.class, paramsGetAssessedCR2);

        assertThat(assessedSubmissionList).hasSize(1);
        assertThat(assessedSubmissionList.getFirst().id()).isEqualTo(submissionId(submissionWithoutSecondAssessment));
        // result for correction round 1 corresponds to the just-submitted second manual result
        // Only the result of the requested correction round comes back. The results used to be an ordered list whose
        // position carried the round, so a tutor who had assessed only the second round produced a null at index 0.
        assertThat(assessedSubmissionList.getFirst().results()).hasSize(1);
        assertThat(assessedSubmissionList.getFirst().results().getFirst()).isNotNull().extracting(ResultDTO::id).isEqualTo(secondSubmittedManualResult.id());

        // make sure that they do not appear for the first correction round as the tutor only assessed the second correction round
        LinkedMultiValueMap<String, String> paramsGetAssessedCR1 = new LinkedMultiValueMap<>();
        paramsGetAssessedCR1.add("correction-round", "0");
        assessedSubmissionList = request.getList("/api/text/exercises/" + exerciseWithParticipation.getId() + "/text-submissions/assessed-by-me", HttpStatus.OK,
                TextSubmissionResponseDTO.class, paramsGetAssessedCR1);

        assertThat(assessedSubmissionList).isEmpty();

        // Student should not have received a result over WebSocket as manual correction is ongoing
        verify(websocketMessagingService, never()).sendMessageToUser(notNull(), userTopic("/topic/newResults"),
                isA(de.tum.cit.aet.artemis.programming.dto.ResultResponseDTO.class));
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @CsvSource({ "true,true", "true,false", "false,true", "false,false" })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void secondCorrectionRoundSaveThenSubmitWithCopiedFeedback(boolean inline, boolean saveBeforeSubmit) throws Exception {
        Exam exam = examUtilService.addExam(textExercise.getCourseViaExerciseGroupOrCourseMember());
        exam.setNumberOfCorrectionRoundsInExam(2);
        ExerciseGroup exerciseGroup = new ExerciseGroup();
        exam.addExerciseGroup(exerciseGroup);
        exam.setVisibleDate(now().minusHours(3));
        exam.setStartDate(now().minusHours(2));
        exam.setEndDate(now().minusHours(1));
        exam = examTestRepository.save(exam);
        exerciseGroup = examTestRepository.findWithExerciseGroupsAndExercisesById(exam.getId()).orElseThrow().getExerciseGroups().getFirst();
        TextExercise exercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup);
        exercise.setAssessmentType(AssessmentType.MANUAL);
        exercise = exerciseRepository.save(exercise);

        var studentParticipation = new StudentParticipation();
        studentParticipation.setExercise(exercise);
        studentParticipation.setParticipant(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        studentParticipation = studentParticipationRepository.save(studentParticipation);
        var submission = ParticipationFactory.generateTextSubmission("First sentence. Second sentence.", Language.ENGLISH, true);
        submission.setParticipation(studentParticipation);
        submission = textSubmissionRepository.save(submission);

        // first correction round as tutor1
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("correction-round", "0");
        var firstRound = request.postWithoutBody("/api/text/exercises/" + exercise.getId() + "/text-submission-without-assessment/lock", HttpStatus.OK,
                TextSubmissionWithoutAssessmentDTO.class, params);
        Set<TextBlockDTO> blocks = new HashSet<>();
        List<FeedbackDTO> firstRoundFeedbacks = new ArrayList<>();
        if (inline) {
            String[] parts = { "First sentence.", "Second sentence." };
            int start = 0;
            for (String part : parts) {
                TextBlock block = new TextBlock().startIndex(start).endIndex(start + part.length()).text(part).submission(submission);
                block.computeId();
                blocks.add(TextBlockDTO.of(block));
                firstRoundFeedbacks.add(FeedbackDTO.of(new Feedback().credits(1.0).type(FeedbackType.MANUAL).reference(block.getId()).detailText("inline " + part)));
                start += part.length() + 1;
            }
        }
        firstRoundFeedbacks.add(FeedbackDTO.of(new Feedback().credits(2.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("general")));
        saveOrSubmitTextAssessment(participationId(firstRound), latestResultId(firstRound), new TextAssessmentDTO(firstRoundFeedbacks, blocks, null), true, HttpStatus.OK);

        // second correction round as tutor2
        userUtilService.changeUser(TEST_PREFIX + "tutor2");
        params = new LinkedMultiValueMap<>();
        params.add("correction-round", "1");
        var secondRound = request.postWithoutBody("/api/text/exercises/" + exercise.getId() + "/text-submission-without-assessment/lock", HttpStatus.OK,
                TextSubmissionWithoutAssessmentDTO.class, params);
        long secondResultId = latestResultId(secondRound);
        assertThat(secondResultId).isNotEqualTo(latestResultId(firstRound));
        List<FeedbackDTO> copied = latestResult(secondRound).feedbacks().stream()
                .map(f -> f.reference() != null ? f : new FeedbackDTO(f.id(), "Revised", "Revised detail", false, null, 1.0, true, f.type(), f.visibility(), null, null, null))
                .toList();
        assertThat(copied).hasSize(inline ? 3 : 1);
        var body = new TextAssessmentDTO(copied, new HashSet<>(blocksOf(secondRound)), null);

        if (saveBeforeSubmit) {
            var saved = saveOrSubmitTextAssessment(participationId(secondRound), secondResultId, body, false, HttpStatus.OK);
            assertThat(saved.id()).isEqualTo(secondResultId);
            body = new TextAssessmentDTO(saved.feedbacks(), new HashSet<>(blocksOf(secondRound)), null);
        }

        var submitted = saveOrSubmitTextAssessment(participationId(secondRound), secondResultId, body, true, HttpStatus.OK);
        assertThat(submitted.id()).isEqualTo(secondResultId);
        assertThat(submitted.completionDate()).isNotNull();
        assertThat(submitted.assessor().login()).isEqualTo(TEST_PREFIX + "tutor2");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void firstCorrectionRoundSaveThenSubmitWithInlineFeedback() throws Exception {
        var submission = ParticipationFactory.generateTextSubmission("First sentence. Second sentence.", Language.ENGLISH, true);
        submission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, submission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        TextBlock block = new TextBlock().startIndex(0).endIndex(15).text("First sentence.").submission(submission);
        block.computeId();
        var feedbacks = List.of(FeedbackDTO.of(new Feedback().credits(1.0).type(FeedbackType.MANUAL).reference(block.getId()).detailText("inline")),
                FeedbackDTO.of(new Feedback().credits(2.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("general")));
        var body = new TextAssessmentDTO(feedbacks, Set.of(TextBlockDTO.of(block)), null);
        saveOrSubmitTextAssessment(submission.getParticipation().getId(), submission.getLatestResult().getId(), body, false, HttpStatus.OK);
        saveOrSubmitTextAssessment(submission.getParticipation().getId(), submission.getLatestResult().getId(), body, true, HttpStatus.OK);
    }

    private void addAssessmentFeedbackAndCheckScore(TextSubmissionWithoutAssessmentDTO submissionWithoutAssessment, List<Feedback> feedbacks, double pointsAwarded,
            long expectedScore) throws Exception {
        feedbacks.add(new Feedback().credits(pointsAwarded).type(FeedbackType.MANUAL_UNREFERENCED).detailText("gj")
                .reference(TextExerciseFactory.generateTextBlock(0, 5, "test" + feedbacks.size()).getId()));
        final TextAssessmentDTO textAssessmentDTO = new TextAssessmentDTO(feedbacks.stream().map(FeedbackDTO::of).toList(), null, null);
        ResultDTO response = request.postWithResponseBody(
                "/api/text/participations/" + participationId(submissionWithoutAssessment) + "/results/" + latestResultId(submissionWithoutAssessment) + "/submit-text-assessment",
                textAssessmentDTO, ResultDTO.class, HttpStatus.OK);
        assertThat(response.score()).isEqualTo(expectedScore);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testdeleteResult() throws Exception {
        Course course = exerciseUtilService.addCourseWithOneExerciseAndSubmissions(TEST_PREFIX, "text", 1);
        Exercise exercise = exerciseRepository.findAllExercisesByCourseId(course.getId()).iterator().next();
        exerciseUtilService.addAssessmentToExercise(exercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        exerciseUtilService.addAssessmentToExercise(exercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor2"));

        var submissions = participationUtilService.getAllSubmissionsOfExercise(exercise);
        Submission submission = submissions.getFirst();
        assertThat(submission.getResults()).hasSize(2);
        Result firstResult = submission.getFirstResult();
        Result lastResult = submission.getLatestResult();
        request.delete("/api/text/participations/" + submission.getParticipation().getId() + "/text-submissions/" + submission.getId() + "/results/" + firstResult.getId(),
                HttpStatus.OK);
        submission = submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(submission.getId());
        assertThat(submission.getResults()).hasSize(1);
        assertThat(submission.getFirstResult()).isEqualTo(lastResult);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testFeedbackIdIsSetCorrectly() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("This is Part 1, and this is Part 2. There is also Part 3.", Language.ENGLISH, true);
        textExerciseUtilService.saveTextSubmission(textExercise, textSubmission, TEST_PREFIX + "student1");
        exerciseDueDatePassed();

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        TextSubmissionWithoutAssessmentDTO submissionWithoutAssessment = request.postWithoutBody(
                "/api/text/exercises/" + textExercise.getId() + "/text-submission-without-assessment/lock", HttpStatus.OK, TextSubmissionWithoutAssessmentDTO.class, params);

        final Set<TextBlock> textBlocksToAssess = Set.of(TextExerciseFactory.generateTextBlock(0, 15, "This is Part 1,"),
                TextExerciseFactory.generateTextBlock(16, 35, " and this is Part 2."), TextExerciseFactory.generateTextBlock(36, 57, " There is also Part 3."));

        List<Feedback> feedbacks = new ArrayList<>();
        textBlocksToAssess.forEach(textBlock -> feedbacks.add(new Feedback().type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 1").reference(textBlock.getId())));
        final TextAssessmentDTO textAssessmentDTO = new TextAssessmentDTO(feedbacks.stream().map(FeedbackDTO::of).toList(),
                textBlocksToAssess.stream().map(TextBlockDTO::of).collect(Collectors.toSet()), null);

        request.postWithResponseBody(
                "/api/text/participations/" + participationId(submissionWithoutAssessment) + "/results/" + latestResultId(submissionWithoutAssessment) + "/submit-text-assessment",
                textAssessmentDTO, ResultDTO.class, HttpStatus.OK);

        Set<TextBlock> textBlocks = textBlockRepository.findAllBySubmissionId(submissionId(submissionWithoutAssessment));
        assertThat(textBlocks).isNotEmpty().allMatch(textBlock -> textBlock.getId() != null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testConsecutiveSaveFailsAfterAddingOrRemovingReferencedFeedback() throws Exception {
        List<TextSubmission> textSubmissions = prepareTextSubmissionsWithFeedbackForAutomaticFeedback();
        final Map<String, TextBlock> blocksSubmission = textSubmissions.stream().flatMap(submission -> submission.getBlocks().stream())
                .collect(Collectors.toMap(TextBlock::getId, block -> block));

        LinkedMultiValueMap<String, String> parameters = new LinkedMultiValueMap<>();
        TextSubmissionWithoutAssessmentDTO textSubmissionWithoutAssessment = request.postWithoutBody(
                "/api/text/exercises/" + textExercise.getId() + "/text-submission-without-assessment/lock", HttpStatus.OK, TextSubmissionWithoutAssessmentDTO.class, parameters);

        final Set<TextBlockDTO> textBlockDTOs = blocksOf(textSubmissionWithoutAssessment).stream()
                // simulate Angular (re-)serialization: keep id/text/indices, drop server-only fields
                .map(oldBlock -> new TextBlockDTO(oldBlock.id(), oldBlock.text(), oldBlock.startIndex(), oldBlock.endIndex(), null)).collect(Collectors.toSet());

        List<Feedback> feedbacks = new ArrayList<>();
        feedbacks.add(
                new Feedback().credits(20.00).type(FeedbackType.MANUAL).detailText("nice submission 3").reference(TextExerciseFactory.generateTextBlock(0, 15, "test3").getId()));
        TextAssessmentDTO dto = new TextAssessmentDTO(feedbacks.stream().map(FeedbackDTO::of).toList(), textBlockDTOs, null);

        // These two lines ensure the call count verification near the end of this test can spot the call
        // made during the PUT /api/text/participations/:id/text-assessment request and not other places.
        int irrelevantCallCount = 1;
        verify(textBlockService, times(irrelevantCallCount)).findAllBySubmissionId(submissionId(textSubmissionWithoutAssessment));

        request.putWithResponseBody(
                "/api/text/participations/" + participationId(textSubmissionWithoutAssessment) + "/results/" + latestResultId(textSubmissionWithoutAssessment) + "/text-assessment",
                dto, ResultDTO.class, HttpStatus.OK);

        feedbacks.removeFirst();
        dto = new TextAssessmentDTO(feedbacks.stream().map(FeedbackDTO::of).toList(), textBlockDTOs, null);

        request.putWithResponseBody(
                "/api/text/participations/" + participationId(textSubmissionWithoutAssessment) + "/results/" + latestResultId(textSubmissionWithoutAssessment) + "/text-assessment",
                dto, ResultDTO.class, HttpStatus.OK);

        var result = request.putWithResponseBody(
                "/api/text/participations/" + participationId(textSubmissionWithoutAssessment) + "/results/" + latestResultId(textSubmissionWithoutAssessment) + "/text-assessment",
                dto, ResultDTO.class, HttpStatus.OK);

        final var textSubmission = textSubmissionRepository.getTextSubmissionWithResultAndTextBlocksAndFeedbackByResultIdElseThrow(result.id());

        // This is to ensure the fix for https://github.com/ls1intum/Artemis/issues/4962 is not removed. Please ensure that problem is not occurring
        // if you remove or change this verification. This test uses a spy because the error was caused by and EntityNotFound exception related to MySQL
        // however the integration tests do not run on MySQL by default so the same code did not produce the same error.
        verify(textBlockService, times(irrelevantCallCount + 3)).findAllBySubmissionId(textSubmission.getId());

        Set<TextBlock> textBlocks = textBlockRepository.findAllBySubmissionId(submissionId(textSubmissionWithoutAssessment));
        final String[] ignoringFields = { "submission.results", "submission.submissionDate", "submission.participation", "submission.blocks", "submission.versions" };
        assertThat(textBlocks).allSatisfy(block -> assertThat(block).usingRecursiveComparison().ignoringFields(ignoringFields).isEqualTo(blocksSubmission.get(block.getId())));
    }

    /**
     * Saves or submits a text assessment.
     *
     * @param participationId   The participation id of a submission.
     * @param latestResultId    The id of the latest result.
     * @param textAssessmentDTO The DTO of the text assessment.
     * @param submit            True, if the text assessment should be submitted. False, if it should only be saved.
     * @param expectedStatus    Expected response status of the request.
     * @return The response of the request in form of a result.
     * @throws Exception If the request fails.
     */
    private ResultDTO saveOrSubmitTextAssessment(Long participationId, Long latestResultId, TextAssessmentDTO textAssessmentDTO, boolean submit, HttpStatus expectedStatus)
            throws Exception {
        if (submit) {
            return request.postWithResponseBody("/api/text/participations/" + participationId + "/results/" + latestResultId + "/submit-text-assessment", textAssessmentDTO,
                    ResultDTO.class, expectedStatus);

        }
        else {
            return request.putWithResponseBody("/api/text/participations/" + participationId + "/results/" + latestResultId + "/text-assessment", textAssessmentDTO,
                    ResultDTO.class, expectedStatus);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getDataForTextEditor_InstructorOwnerBeforePublication_Forbidden() throws Exception {
        // create exam
        Exam exam = examUtilService.addExamWithExerciseGroup(course, true);
        exam.setStartDate(now().minusHours(2));
        exam.setEndDate(now().minusHours(1));
        exam.setVisibleDate(now().minusHours(3));
        exam.setPublishResultsDate(now().plusHours(3));

        // creating exercise
        ExerciseGroup exerciseGroup = exam.getExerciseGroups().getFirst();

        TextExercise textExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup);
        exerciseGroup.addExercise(textExercise);
        exerciseGroupRepository.save(exerciseGroup);
        textExercise = exerciseRepository.save(textExercise);

        examTestRepository.save(exam);

        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Some text", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmissionWithResultAndAssessor(textExercise, textSubmission, TEST_PREFIX + "instructor1", TEST_PREFIX + "tutor1");
        request.get("/api/text/text-editor/" + textSubmission.getParticipation().getId(), HttpStatus.FORBIDDEN, TextParticipationDTO.class);
        request.get("/api/text/participations/" + textSubmission.getParticipation().getId() + "/text-editor", HttpStatus.FORBIDDEN, TextParticipationDTO.class);
        request.get("/api/text/participations/" + textSubmission.getParticipation().getId() + "/text-editor/for-staff", HttpStatus.OK, TextParticipationDTO.class);

    }

    @ParameterizedTest
    @EnumSource(value = CourseRole.class, names = { "STUDENT", "TEACHING_ASSISTANT", "INSTRUCTOR" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void textStaffEditorAuthorizesOwningCourseBeforeExerciseType(CourseRole role) throws Exception {
        var exercise = FileUploadExerciseFactory.generateFileUploadExercise(now().minusDays(1), now().plusDays(1), now().plusDays(2), "png,pdf", course);
        exercise = exerciseRepository.save(exercise);
        var participation = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student2");
        var caller = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        userUtilService.unenrollUserFromCourse(caller, course);
        // The instructor case has membership only in another course.
        var membershipCourse = role == CourseRole.INSTRUCTOR ? courseUtilService.addEnrolledEmptyCourse("foreigntexteditortype") : course;
        userUtilService.unenrollUserFromCourse(caller, membershipCourse);
        userUtilService.enrollUserInCourse(caller, membershipCourse, role);
        request.get("/api/text/participations/" + participation.getId() + "/text-editor/for-staff",
                role == CourseRole.TEACHING_ASSISTANT ? HttpStatus.BAD_REQUEST : HttpStatus.FORBIDDEN, TextParticipationDTO.class);
        assertThat(studentParticipationRepository.findByIdWithSubmissionsElseThrow(participation.getId()).getSubmissions()).isEmpty();
    }

}
