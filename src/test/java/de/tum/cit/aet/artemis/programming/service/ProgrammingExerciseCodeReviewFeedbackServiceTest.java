package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseCodeReviewFeedbackService.NON_GRADED_FEEDBACK_SUGGESTION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackSeverity;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackItemDTO;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.athena.api.AthenaFeedbackApi;
import de.tum.cit.aet.artemis.athena.dto.ProgrammingFeedbackDTO;
import de.tum.cit.aet.artemis.core.exception.ApiProfileNotPresentException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.exercise.service.SubmissionService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.dto.ResultResponseDTO;

/**
 * Unit tests for the non-graded feedback a student can request while working on a programming exercise.
 * <p>
 * Callers must ensure Athena is enabled for the exercise's course before invoking the request; the service itself
 * only guards against a missing Athena profile. Once accepted, the interesting part is what the result written for the
 * student says - an empty placeholder while the generation runs, the suggestions once they arrive, and an unsuccessful
 * result rather than nothing at all when the generation fails.
 */
@ExtendWith(MockitoExtension.class)
class ProgrammingExerciseCodeReviewFeedbackServiceTest {

    private static final long EXERCISE_ID = 7L;

    private static final long PARTICIPATION_ID = 10L;

    private static final CourseAthenaConfigDTO ATHENA_CONFIG = new CourseAthenaConfigDTO(false, true, 0, 0);

    @Mock
    private AthenaFeedbackApi athenaFeedbackApi;

    @Mock
    private SubmissionService submissionService;

    @Mock
    private UserTestRepository userRepository;

    @Mock
    private ResultService resultService;

    @Mock
    private ResultTestRepository resultRepository;

    @Mock
    private ProgrammingExerciseParticipationService programmingExerciseParticipationService;

    @Mock
    private ProgrammingMessagingService programmingMessagingService;

    private ProgrammingExercise exercise;

    private ProgrammingExerciseStudentParticipation participation;

    private ProgrammingSubmission submission;

    private User requestingUser;

    @BeforeEach
    void setUp() throws Exception {
        exercise = new ProgrammingExercise();
        exercise.setId(EXERCISE_ID);
        exercise.setMaxPoints(10.0);
        var course = new Course();
        course.setAccuracyOfScores(2);
        exercise.setCourse(course);
        participation = new ProgrammingExerciseStudentParticipation();
        participation.setId(PARTICIPATION_ID);
        participation.setProgrammingExercise(exercise);
        submission = new ProgrammingSubmission();
        submission.setId(50L);
        submission.setParticipation(participation);
        participation.setSubmissions(new java.util.HashSet<>(Set.of(submission)));
        requestingUser = new User();
        requestingUser.setId(1L);
        requestingUser.setLogin("ge12abc");
    }

    private ProgrammingExerciseCodeReviewFeedbackService serviceWithAthena(Optional<AthenaFeedbackApi> api) {
        return new ProgrammingExerciseCodeReviewFeedbackService(api, submissionService, userRepository, resultService, resultRepository, programmingExerciseParticipationService,
                programmingMessagingService);
    }

    @Test
    void withoutAthena_theRequestIsRefused() {
        // Callers are expected to ensure Athena is enabled before calling; if it isn't, this is a misconfiguration, not a case to fall back on.
        var service = serviceWithAthena(Optional.empty());

        assertThatExceptionOfType(ApiProfileNotPresentException.class).isThrownBy(() -> service.handleNonGradedFeedbackRequest(participation, exercise, ATHENA_CONFIG));
    }

    @Test
    void withAthena_theRateLimitIsCheckedBeforeAnythingIsGenerated() throws Exception {
        // Generation costs money per request, so the limit has to stop the request rather than the result being discarded later.
        var service = serviceWithAthena(Optional.of(athenaFeedbackApi));
        org.mockito.Mockito.doThrow(new BadRequestAlertException("too many requests", "participation", "rateLimitExceeded")).when(athenaFeedbackApi)
                .checkRateLimitOrThrow(participation);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> service.handleNonGradedFeedbackRequest(participation, exercise, ATHENA_CONFIG));

        // The limit has to stop the request before any generation is started.
        verify(submissionService, never()).saveNewEmptyResult(any());
    }

    /**
     * Everything the automatic generation needs before it reaches Athena.
     */
    private Result withAnEmptyResultForTheLatestSubmission() throws Exception {
        when(programmingExerciseParticipationService.findProgrammingExerciseParticipationWithLatestSubmissionAndResult(PARTICIPATION_ID)).thenReturn(participation);
        var automaticResult = new Result();
        automaticResult.setId(91L);
        when(submissionService.saveNewEmptyResult(submission)).thenReturn(automaticResult);
        lenient().when(resultRepository.save(automaticResult)).thenReturn(automaticResult);
        lenient().when(resultService.storeFeedbackInResult(eq(automaticResult), any(), eq(true))).thenReturn(automaticResult);
        return automaticResult;
    }

    @Test
    void generatingFeedback_firstPublishesAPlaceholderResultSoTheStudentSeesTheRequestIsInWork() throws Exception {
        // Generation takes minutes; without this the student sees nothing at all and assumes the request was lost.
        var service = serviceWithAthena(Optional.of(athenaFeedbackApi));
        var automaticResult = withAnEmptyResultForTheLatestSubmission();
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser))).thenReturn(List.of());
        var firstPublished = new java.util.concurrent.atomic.AtomicReference<ZonedDateTime>();
        org.mockito.Mockito.doAnswer(invocation -> {
            if (firstPublished.get() == null) {
                Result placeholder = invocation.getArgument(0);
                assertThat(placeholder.getScore()).isNull();
                assertThat(placeholder.isSuccessful()).isNull();
                firstPublished.set(placeholder.getCompletionDate());
            }
            return null;
        }).when(programmingMessagingService).notifyUserAboutNewResult(any(), any());
        ZonedDateTime publishedAt = ZonedDateTime.now();

        service.generateAutomaticNonGradedFeedback(participation, exercise, ATHENA_CONFIG, requestingUser);

        ZonedDateTime completionDateWhenFirstPublished = firstPublished.get();
        assertThat(automaticResult.getAssessmentType()).isEqualTo(AssessmentType.AUTOMATIC_ATHENA);
        assertThat(automaticResult.isRated()).isTrue();
        // A result without a completion date is not shown at all, so the placeholder is dated into the future while the work
        // runs; the date is captured at the moment it is published because the finished result overwrites it.
        assertThat(completionDateWhenFirstPublished).isNotNull().isAfter(publishedAt);
        verify(programmingMessagingService, org.mockito.Mockito.atLeastOnce()).notifyUserAboutNewResult(automaticResult, participation);
    }

    @Test
    void completionBroadcastIncludesPersistedFeedbackIdsForLongSuggestions() throws Exception {
        var placeholder = withAnEmptyResultForTheLatestSubmission();
        var description = "Long suggestion ".repeat(200);
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser)))
                .thenReturn(List.of(suggestion("src/Main.java", description, 1, null, 6.0)));

        // Merging an existing result assigns generated IDs to the managed copy, not the placeholder.
        var saved = new Result();
        saved.setId(placeholder.getId());
        var persisted = new Feedback();
        persisted.setId(123L);
        persisted.setDetailText(description);
        saved.addFeedback(persisted);
        when(resultService.storeFeedbackInResult(eq(placeholder), any(), eq(true))).thenReturn(saved);

        serviceWithAthena(Optional.of(athenaFeedbackApi)).generateAutomaticNonGradedFeedback(participation, exercise, ATHENA_CONFIG, requestingUser);

        ArgumentCaptor<Result> messages = ArgumentCaptor.captor();
        verify(programmingMessagingService, org.mockito.Mockito.times(2)).notifyUserAboutNewResult(messages.capture(), eq(participation));
        assertThat(messages.getAllValues().getFirst()).isSameAs(placeholder);
        assertThat(messages.getValue().getFeedbacks()).singleElement().satisfies(feedback -> {
            assertThat(feedback.getId()).isEqualTo(persisted.getId());
            assertThat(feedback.getHasLongFeedbackText()).isTrue();
        });
    }

    @Test
    void generatingFeedback_forAParticipationWithoutASubmission_isRefused() throws Exception {
        var service = serviceWithAthena(Optional.of(athenaFeedbackApi));
        participation.setSubmissions(Set.of());
        when(programmingExerciseParticipationService.findProgrammingExerciseParticipationWithLatestSubmissionAndResult(PARTICIPATION_ID)).thenReturn(participation);

        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> service.generateAutomaticNonGradedFeedback(participation, exercise, ATHENA_CONFIG, requestingUser));
    }

    private static ProgrammingFeedbackDTO suggestion(String filePath, String description, Integer lineStart, Integer lineEnd, double credits) {
        return suggestion("title", filePath, description, lineStart, lineEnd, credits);
    }

    private static ProgrammingFeedbackDTO suggestion(String title, String filePath, String description, Integer lineStart, Integer lineEnd, double credits) {
        return new ProgrammingFeedbackDTO(1L, EXERCISE_ID, 50L, title, description, credits, null, filePath, lineStart, lineEnd, null);
    }

    private List<Feedback> generatedFeedbacks(ProgrammingExerciseCodeReviewFeedbackService service) throws Exception {
        service.generateAutomaticNonGradedFeedback(participation, exercise, ATHENA_CONFIG, requestingUser);
        ArgumentCaptor<List<Feedback>> feedbacks = ArgumentCaptor.captor();
        verify(resultService).storeFeedbackInResult(any(), feedbacks.capture(), anyBoolean());
        return feedbacks.getValue();
    }

    @Test
    void generatingFeedback_referencesTheLineRangeASuggestionAppliesTo_andKeepsAthenasTitle() throws Exception {
        // The student has to be able to find the place the suggestion is about; the reference is what the editor anchors on
        // and what the feedback panel shows as a code excerpt, so the title is free to be Athena's own.
        var service = serviceWithAthena(Optional.of(athenaFeedbackApi));
        withAnEmptyResultForTheLatestSubmission();
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser)))
                .thenReturn(List.of(suggestion("Extract a helper method", "src/Main.java", "extract this", 10, 20, 0.0)));

        var feedbacks = generatedFeedbacks(service);

        assertThat(feedbacks).hasSize(1);
        assertThat(feedbacks.getFirst().getText()).isEqualTo(NON_GRADED_FEEDBACK_SUGGESTION + "Extract a helper method");
        assertThat(feedbacks.getFirst().getReference()).isEqualTo("file:src/Main.java_line:10-20");
        assertThat(feedbacks.getFirst().getDetailText()).isEqualTo("extract this");
    }

    @Test
    void generatingFeedback_forASuggestionAboutASingleLine_referencesThatLine() throws Exception {
        var service = serviceWithAthena(Optional.of(athenaFeedbackApi));
        withAnEmptyResultForTheLatestSubmission();
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser)))
                .thenReturn(List.of(suggestion("Rename this variable", "src/Main.java", "rename this", 10, null, 0.0)));

        var feedbacks = generatedFeedbacks(service);

        assertThat(feedbacks.getFirst().getText()).isEqualTo(NON_GRADED_FEEDBACK_SUGGESTION + "Rename this variable");
        assertThat(feedbacks.getFirst().getReference()).isEqualTo("file:src/Main.java_line:10");
    }

    @Test
    void generatingFeedback_forASuggestionWithoutATitle_namesTheFileAndLine() throws Exception {
        var service = serviceWithAthena(Optional.of(athenaFeedbackApi));
        withAnEmptyResultForTheLatestSubmission();
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser)))
                .thenReturn(List.of(suggestion("  ", "src/Main.java", "extract this", 10, 20, 0.0)));

        var feedbacks = generatedFeedbacks(service);

        // Athena numbers lines from 0 like the reference does, but a title names them the way the student reads them.
        assertThat(feedbacks.getFirst().getText()).isEqualTo(NON_GRADED_FEEDBACK_SUGGESTION + "File src/Main.java at lines 11-21");
        assertThat(feedbacks.getFirst().getReference()).isEqualTo("file:src/Main.java_line:10-20");
    }

    @Test
    void generatingFeedback_forASuggestionAboutTheFirstLine_referencesThatLine() throws Exception {
        var service = serviceWithAthena(Optional.of(athenaFeedbackApi));
        withAnEmptyResultForTheLatestSubmission();
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser)))
                .thenReturn(List.of(suggestion("", "src/Main.java", "add a package declaration", 0, null, 0.0)));

        var feedbacks = generatedFeedbacks(service);

        assertThat(feedbacks.getFirst().getText()).isEqualTo(NON_GRADED_FEEDBACK_SUGGESTION + "File src/Main.java at line 1");
        assertThat(feedbacks.getFirst().getReference()).isEqualTo("file:src/Main.java_line:0");
    }

    @Test
    void generatingFeedback_withAnOverlongTitle_fitsTheFeedbackTextColumn() throws Exception {
        var service = serviceWithAthena(Optional.of(athenaFeedbackApi));
        withAnEmptyResultForTheLatestSubmission();
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser)))
                .thenReturn(List.of(suggestion("x".repeat(600), "src/Main.java", "extract this", 10, null, 0.0)));

        var feedbacks = generatedFeedbacks(service);

        assertThat(feedbacks.getFirst().getText()).startsWith(NON_GRADED_FEEDBACK_SUGGESTION).hasSize(500);
    }

    @Test
    void generatingFeedback_forASuggestionAboutAWholeFile_namesOnlyTheFile() throws Exception {
        var service = serviceWithAthena(Optional.of(athenaFeedbackApi));
        withAnEmptyResultForTheLatestSubmission();
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser)))
                .thenReturn(List.of(suggestion("src/Main.java", "split this class", null, null, 0.0)));

        var feedbacks = generatedFeedbacks(service);

        assertThat(feedbacks.getFirst().getText()).contains("src/Main.java").doesNotContain("line");
        assertThat(feedbacks.getFirst().getReference()).as("a suggestion about a whole file anchors on nothing in particular").isNull();
    }

    @Test
    void generatingFeedback_dropsSuggestionsThatNameNoFileOrCarryNoText() throws Exception {
        // Such a suggestion would render as an empty feedback card the student cannot act on.
        var service = serviceWithAthena(Optional.of(athenaFeedbackApi));
        withAnEmptyResultForTheLatestSubmission();
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser))).thenReturn(List
                .of(suggestion(null, "no file", 1, null, 0.0), suggestion("src/Main.java", null, 1, null, 0.0), suggestion("src/Main.java", "the only usable one", 1, null, 0.0)));

        var feedbacks = generatedFeedbacks(service);

        assertThat(feedbacks).hasSize(1);
        assertThat(feedbacks.getFirst().getDetailText()).isEqualTo("the only usable one");
    }

    @Test
    void severityUsesTheAthenaWireFormatAndRemainsOptional() {
        var mapper = de.tum.cit.aet.artemis.core.util.JsonObjectMapper.get();
        for (var severity : FeedbackSeverity.values()) {
            var dto = new ProgrammingFeedbackDTO(1L, EXERCISE_ID, 50L, "title", "details", 1, null, "src/Main.java", 1, 1, severity);
            String json = mapper.writeValueAsString(dto);
            assertThat(json).contains("\"severity\":\"" + severity.name().toLowerCase(java.util.Locale.ROOT) + "\"");
            assertThat(mapper.readValue(json, ProgrammingFeedbackDTO.class).severity()).isEqualTo(severity);
        }
        var legacy = suggestion("src/Main.java", "details", 1, 1, 0);
        assertThat(mapper.readValue(mapper.writeValueAsString(legacy), ProgrammingFeedbackDTO.class).severity()).isNull();
        String known = mapper.writeValueAsString(new ProgrammingFeedbackDTO(1L, EXERCISE_ID, 50L, "title", "details", 1, null, "src/Main.java", 1, 1, FeedbackSeverity.HIGH));
        String unknown = known.replace("\"high\"", "\"critical\"");
        var response = mapper.readValue("[" + unknown + "," + known + "]", ProgrammingFeedbackDTO[].class);
        assertThat(response).extracting(ProgrammingFeedbackDTO::severity).containsExactly(null, FeedbackSeverity.HIGH);
    }

    @Test
    void generatingFeedback_preservesSeverityAndSortsIndependentlyOfCredits() throws Exception {
        var service = serviceWithAthena(Optional.of(athenaFeedbackApi));
        withAnEmptyResultForTheLatestSubmission();
        var low = new ProgrammingFeedbackDTO(1L, EXERCISE_ID, 50L, "low", "low", 5, null, "src/Main.java", 1, 1, FeedbackSeverity.LOW);
        var high = new ProgrammingFeedbackDTO(2L, EXERCISE_ID, 50L, "high", "high", 0, null, "src/Main.java", 1, 1, FeedbackSeverity.HIGH);
        var medium = new ProgrammingFeedbackDTO(3L, EXERCISE_ID, 50L, "medium", "medium", -5, null, "src/Main.java", 1, 1, FeedbackSeverity.MEDIUM);
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser)))
                .thenReturn(List.of(suggestion("src/Main.java", "unclassified", 1, 1, -10), low, high, medium));

        var feedbacks = generatedFeedbacks(service);

        assertThat(feedbacks).extracting(Feedback::getSeverity).containsExactly(FeedbackSeverity.HIGH, FeedbackSeverity.MEDIUM, FeedbackSeverity.LOW, null);
        assertThat(feedbacks).extracting(Feedback::getCredits).containsExactly(0.0, -5.0, 5.0, -10.0);
        assertThat(ProgrammingFeedbackDTO.of(EXERCISE_ID, 50L, feedbacks.getFirst()).severity()).isEqualTo(FeedbackSeverity.HIGH);
        assertThat(de.tum.cit.aet.artemis.assessment.dto.FeedbackDTO.of(feedbacks.getFirst()).severity()).isEqualTo(FeedbackSeverity.HIGH);
        assertThat(ResultResponseDTO.FeedbackDTO.of(FeedbackItemDTO.of(feedbacks.getFirst())).severity()).isEqualTo(FeedbackSeverity.HIGH);
    }

    @Test
    void generatingFeedback_marksTheResultSuccessfulOnceTheSuggestionsAreStored() throws Exception {
        var service = serviceWithAthena(Optional.of(athenaFeedbackApi));
        var automaticResult = withAnEmptyResultForTheLatestSubmission();
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser)))
                .thenReturn(List.of(suggestion("src/Main.java", "extract this", 1, null, 0.0)));

        service.generateAutomaticNonGradedFeedback(participation, exercise, ATHENA_CONFIG, requestingUser);

        assertThat(automaticResult.isSuccessful()).isTrue();
        assertThat(automaticResult.getCompletionDate()).isCloseTo(ZonedDateTime.now(), org.assertj.core.api.Assertions.within(1, ChronoUnit.MINUTES));
    }

    @Test
    void generatingFeedback_whenAthenaFails_leavesAnUnsuccessfulResultRatherThanNothing() throws Exception {
        // The placeholder result is already visible; leaving it as it is would show the student a request that never ends.
        var service = serviceWithAthena(Optional.of(athenaFeedbackApi));
        var automaticResult = withAnEmptyResultForTheLatestSubmission();
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser)))
                .thenThrow(new IllegalStateException("Athena is unreachable"));

        service.generateAutomaticNonGradedFeedback(participation, exercise, ATHENA_CONFIG, requestingUser);

        assertThat(automaticResult.isSuccessful()).isFalse();
        assertThat(automaticResult.getCompletionDate()).isCloseTo(ZonedDateTime.now(), org.assertj.core.api.Assertions.within(1, ChronoUnit.MINUTES));
        verify(resultRepository, org.mockito.Mockito.atLeastOnce()).save(automaticResult);
        verify(programmingMessagingService, org.mockito.Mockito.atLeast(2)).notifyUserAboutNewResult(automaticResult, participation);
    }

    @Test
    void generatingFeedback_whenStorageFails_clearsTheCalculatedScore() throws Exception {
        var automaticResult = withAnEmptyResultForTheLatestSubmission();
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser)))
                .thenReturn(List.of(suggestion("src/Main.java", "feedback", 1, null, 6.0)));
        org.mockito.Mockito.doAnswer(invocation -> {
            assertThat(automaticResult.getScore()).isEqualTo(60.0);
            throw new IllegalStateException("Feedback storage failed");
        }).when(resultService).storeFeedbackInResult(eq(automaticResult), any(), eq(true));

        serviceWithAthena(Optional.of(athenaFeedbackApi)).generateAutomaticNonGradedFeedback(participation, exercise, ATHENA_CONFIG, requestingUser);

        assertThat(automaticResult.getScore()).isNull();
        assertThat(automaticResult.isSuccessful()).isFalse();
        verify(resultRepository, org.mockito.Mockito.times(2)).save(automaticResult);
        verify(programmingMessagingService, org.mockito.Mockito.times(2)).notifyUserAboutNewResult(automaticResult, participation);
    }

    @Test
    void generatingFeedback_whenCompletionNotificationFails_preservesTheStoredScore() throws Exception {
        var automaticResult = withAnEmptyResultForTheLatestSubmission();
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser)))
                .thenReturn(List.of(suggestion("src/Main.java", "feedback", 1, null, 6.0)));
        org.mockito.Mockito.doNothing().doThrow(new IllegalStateException("Websocket delivery failed")).when(programmingMessagingService).notifyUserAboutNewResult(automaticResult,
                participation);

        serviceWithAthena(Optional.of(athenaFeedbackApi)).generateAutomaticNonGradedFeedback(participation, exercise, ATHENA_CONFIG, requestingUser);

        assertThat(automaticResult.getScore()).isEqualTo(60.0);
        assertThat(automaticResult.isSuccessful()).isTrue();
        verify(resultRepository).save(automaticResult);
        var calls = inOrder(programmingMessagingService, resultService);
        calls.verify(programmingMessagingService).notifyUserAboutNewResult(automaticResult, participation);
        calls.verify(resultService).storeFeedbackInResult(eq(automaticResult), any(), eq(true));
        calls.verify(programmingMessagingService).notifyUserAboutNewResult(automaticResult, participation);
    }

    @Test
    void generatingFeedback_usesAllAthenaCreditsAndLeavesTheOfficialResultUnchanged() throws Exception {
        var service = serviceWithAthena(Optional.of(athenaFeedbackApi));
        var previousResult = new Result();
        previousResult.setId(80L);
        previousResult.setScore(80.0);
        submission.setResults(Set.of(previousResult));
        var automaticResult = withAnEmptyResultForTheLatestSubmission();
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser))).thenReturn(
                List.of(suggestion(null, "no file", 1, null, 1.0), suggestion("src/Main.java", null, 1, null, 2.0), suggestion("src/Main.java", "visible", 1, null, 3.0)));

        var feedbacks = generatedFeedbacks(service);

        assertThat(feedbacks).hasSize(1);
        assertThat(automaticResult.getScore()).isEqualTo(60.0);
        assertThat(automaticResult.isSuccessful()).isTrue();
        assertThat(previousResult.getScore()).isEqualTo(80.0);
        assertThat(previousResult.isSuccessful()).isFalse();
        verify(resultService).storeFeedbackInResult(eq(automaticResult), any(), eq(true));
    }

    @ParameterizedTest
    @CsvSource({ "0, 10, 0", "1, 3, 33.33", "2.99999999, 3, 100", "-1, 10, -10", "12, 10, 120" })
    void generatingFeedback_preservesZeroAndRoundsWithoutReweighting(double credits, double maxPoints, double expectedScore) throws Exception {
        var automaticResult = withAnEmptyResultForTheLatestSubmission();
        exercise.setMaxPoints(maxPoints);
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser)))
                .thenReturn(List.of(suggestion("src/Main.java", "feedback", 1, null, credits)));

        serviceWithAthena(Optional.of(athenaFeedbackApi)).generateAutomaticNonGradedFeedback(participation, exercise, ATHENA_CONFIG, requestingUser);

        assertThat(automaticResult.getScore()).isEqualTo(expectedScore);
        assertThat(automaticResult.isSuccessful()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(doubles = { Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.MAX_VALUE })
    void generatingFeedback_withInvalidCreditsHasNoScore(double credits) throws Exception {
        var automaticResult = withAnEmptyResultForTheLatestSubmission();
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser)))
                .thenReturn(List.of(suggestion(null, "hidden invalid credits", 1, null, credits), suggestion("src/Main.java", "valid", 1, null, 2.0)));

        serviceWithAthena(Optional.of(athenaFeedbackApi)).generateAutomaticNonGradedFeedback(participation, exercise, ATHENA_CONFIG, requestingUser);

        assertThat(automaticResult.getScore()).isNull();
        assertThat(automaticResult.isSuccessful()).isTrue();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(doubles = { 0, -1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY })
    void generatingFeedback_withInvalidMaxPointsHasNoScore(Double maxPoints) throws Exception {
        var automaticResult = withAnEmptyResultForTheLatestSubmission();
        exercise.setMaxPoints(maxPoints);
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser)))
                .thenReturn(List.of(suggestion("src/Main.java", "feedback", 1, null, 6.0)));

        serviceWithAthena(Optional.of(athenaFeedbackApi)).generateAutomaticNonGradedFeedback(participation, exercise, ATHENA_CONFIG, requestingUser);

        assertThat(automaticResult.getScore()).isNull();
        assertThat(automaticResult.isSuccessful()).isTrue();
    }

    @Test
    void generatingFeedback_withAnEmptyResponseHasNoScore() throws Exception {
        var automaticResult = withAnEmptyResultForTheLatestSubmission();
        when(athenaFeedbackApi.getProgrammingFeedbackSuggestions(eq(exercise), eq(ATHENA_CONFIG), eq(submission), anyBoolean(), eq(requestingUser))).thenReturn(List.of());

        serviceWithAthena(Optional.of(athenaFeedbackApi)).generateAutomaticNonGradedFeedback(participation, exercise, ATHENA_CONFIG, requestingUser);

        assertThat(automaticResult.getScore()).isNull();
        assertThat(automaticResult.isSuccessful()).isTrue();
    }
}
