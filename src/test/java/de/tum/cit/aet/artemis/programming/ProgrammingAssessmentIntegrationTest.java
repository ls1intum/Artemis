package de.tum.cit.aet.artemis.programming;

import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.userTopic;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.isA;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.notNull;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.assertj.core.data.Offset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentNote;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Complaint;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintResponse;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.ComplaintRequestDTO;
import de.tum.cit.aet.artemis.assessment.repository.AssessmentNoteRepository;
import de.tum.cit.aet.artemis.assessment.repository.FeedbackRepository;
import de.tum.cit.aet.artemis.assessment.repository.GradingCriterionRepository;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.util.TestResourceUtils;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseAssessmentDashboardDTO;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.StaticCodeAnalysisTool;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingAssessmentResultDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingAssessmentResultDTO.ProgrammingAssessmentFeedbackDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingAssessmentUpdateDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingManualResultRequestDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingManualResultRequestDTO.ProgrammingManualFeedbackDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionForAssessmentDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionForTutorAssessmentDTO;
import de.tum.cit.aet.artemis.programming.dto.ResultResponseDTO;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;
import de.tum.cit.aet.artemis.programming.util.ProgrammingRequests;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.util.TextExerciseFactory;

class ProgrammingAssessmentIntegrationTest extends AbstractProgrammingIntegrationIndependentTest {

    private static final String TEST_PREFIX = "programmingassessment";

    private final Double offsetByTenThousandth = 0.0001;

    private ProgrammingExercise programmingExercise;

    private ProgrammingSubmission programmingSubmission;

    private ProgrammingExerciseStudentParticipation programmingExerciseStudentParticipation;

    private Result manualResult;

    @Autowired
    private GradingCriterionRepository gradingCriterionRepository;

    @Autowired
    private FeedbackRepository feedbackRepository;

    @Autowired
    private AssessmentNoteRepository assessmentNoteRepository;

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void manualResultAuthorizesBeforeRejectingAnotherExerciseType(boolean authorizedCourse) throws Exception {
        Course course = authorizedCourse ? programmingExercise.getCourseViaExerciseGroupOrCourseMember() : courseUtilService.createCourse();
        var exercise = exerciseRepository
                .save(TextExerciseFactory.generateTextExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(1), ZonedDateTime.now().plusDays(2), course));
        var participation = studentParticipationRepository
                .save(ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, exercise, userUtilService.getUserByLogin(TEST_PREFIX + "student1")));
        long resultCount = resultRepository.count();

        request.put("/api/programming/participations/" + participation.getId() + "/manual-results",
                Map.of("rated", true, "score", 0.0, "successful", false, "feedbacks", List.of()), authorizedCourse ? HttpStatus.BAD_REQUEST : HttpStatus.FORBIDDEN);

        assertThat(resultRepository.count()).isEqualTo(resultCount);
        assertThat(studentParticipationRepository.findByIdElseThrow(participation.getId()).getExercise().getId()).isEqualTo(exercise.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void assessmentLockAuthorizesBeforeRejectingAnotherSubmissionType(boolean authorizedCourse) throws Exception {
        Course course = authorizedCourse ? programmingExercise.getCourseViaExerciseGroupOrCourseMember() : courseUtilService.createCourse();
        var exercise = exerciseRepository
                .save(TextExerciseFactory.generateTextExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(1), ZonedDateTime.now().plusDays(2), course));
        var participation = studentParticipationRepository
                .save(ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, exercise, userUtilService.getUserByLogin(TEST_PREFIX + "student1")));
        TextSubmission textSubmission = new TextSubmission();
        textSubmission.setText("Unchanged text submission");
        textSubmission.setParticipation(participation);
        textSubmission = submissionRepository.save(textSubmission);
        long resultCount = resultRepository.count();

        request.get("/api/programming/programming-submissions/" + textSubmission.getId() + "/lock", authorizedCourse ? HttpStatus.BAD_REQUEST : HttpStatus.FORBIDDEN, Map.class);

        assertThat(resultRepository.count()).isEqualTo(resultCount);
        assertThat(((TextSubmission) submissionRepository.findByIdElseThrow(textSubmission.getId())).getText()).isEqualTo("Unchanged text submission");
        assertThat(submissionRepository.findByIdElseThrow(textSubmission.getId()).getParticipation().getId()).isEqualTo(participation.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void manualResultValidatesGradingInstructionOwnership(boolean ownInstruction) throws Exception {
        var instructionExercise = ownInstruction ? programmingExercise
                : programmingExerciseUtilService.addProgrammingExerciseToCourse(
                        courseRepository.findByIdWithEagerExercisesElseThrow(programmingExercise.getCourseViaExerciseGroupOrCourseMember().getId()), false);
        var criteria = gradingCriterionRepository.saveAll(exerciseUtilService.addGradingInstructionsToExercise(instructionExercise));
        long instructionId = criteria.getFirst().getStructuredGradingInstructions().iterator().next().getId();
        var feedback = Map.of("detailText", "structured feedback", "credits", 1, "type", "MANUAL_UNREFERENCED", "gradingInstruction", Map.of("id", instructionId));
        // Reusing one instruction is valid; a client-supplied exercise id must not authorize a foreign instruction.
        var body = Map.of("rated", true, "score", 20, "exerciseId", instructionExercise.getId(), "feedbacks", List.of(feedback, feedback));
        var originalResultIds = resultRepository.findAllBySubmissionParticipationIdOrderByCompletionDateDesc(programmingExerciseStudentParticipation.getId()).stream()
                .map(Result::getId).toList();
        var result = request.putWithResponseBody("/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results", body,
                ProgrammingAssessmentResultDTO.class, ownInstruction ? HttpStatus.OK : HttpStatus.BAD_REQUEST);

        if (ownInstruction) {
            assertThat(result.feedbacks()).filteredOn(item -> item.type() == FeedbackType.MANUAL_UNREFERENCED).hasSize(2).allSatisfy(item -> {
                assertThat(item.gradingInstruction().gradingScale()).isEqualTo("good test");
                assertThat(item.gradingInstruction().instructionDescription()).isNotBlank();
            });
            assertThat(resultRepository.findByIdWithEagerFeedbacksElseThrow(result.id()).getFeedbacks()).filteredOn(item -> item.getType() == FeedbackType.MANUAL_UNREFERENCED)
                    .hasSize(2).allSatisfy(item -> assertThat(item.getGradingInstruction().getId()).isEqualTo(instructionId));
        }
        else {
            assertThat(resultRepository.findAllBySubmissionParticipationIdOrderByCompletionDateDesc(programmingExerciseStudentParticipation.getId())).extracting(Result::getId)
                    .containsExactlyInAnyOrderElementsOf(originalResultIds);
        }
    }

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 3, 2, 0, 2);
        var course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndTestCases(TEST_PREFIX);
        programmingExercise = ExerciseUtilService.getFirstExerciseWithType(course, ProgrammingExercise.class);
        programmingExercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        programmingExercise.setBuildAndTestStudentSubmissionsAfterDueDate(ZonedDateTime.now().minusDays(1));
        programmingExerciseRepository.save(programmingExercise);
        programmingExercise = programmingExerciseRepository.findWithEagerStudentParticipationsById(programmingExercise.getId()).orElseThrow();

        exerciseUtilService.addMaxScoreAndBonusPointsToExercise(programmingExercise);
        programmingSubmission = ParticipationFactory.generateProgrammingSubmission(true);
        programmingSubmission = programmingExerciseUtilService.addProgrammingSubmissionWithResultAndAssessor(programmingExercise, programmingSubmission, TEST_PREFIX + "student1",
                TEST_PREFIX + "tutor1", AssessmentType.SEMI_AUTOMATIC, true);

        programmingExerciseStudentParticipation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student2");
        programmingSubmission.setParticipation(programmingExerciseStudentParticipation);
        // A new manual result and submission are created during the locking of submission for manual assessment
        // The new result has an assessment type, automatic feedbacks and assessor
        var automaticFeedback = new Feedback().credits(0.0).detailText("asdfasdf").type(FeedbackType.AUTOMATIC).text("asdf");
        var automaticFeedbacks = new ArrayList<Feedback>();
        automaticFeedbacks.add(automaticFeedback);
        var newManualResult = participationUtilService.addResultToSubmission(AssessmentType.SEMI_AUTOMATIC, ZonedDateTime.now(), programmingSubmission, TEST_PREFIX + "tutor1",
                automaticFeedbacks);
        // Set submission of newResult
        programmingExerciseUtilService.addProgrammingSubmissionToResultAndParticipation(newManualResult, programmingExerciseStudentParticipation, "123");

        List<Feedback> feedbacks = ParticipationFactory.generateFeedback().stream().peek(feedback -> feedback.setDetailText("Good work here"))
                .collect(Collectors.toCollection(ArrayList::new));
        manualResult = ParticipationFactory.generateResult(true, 90D);
        manualResult.setFeedbacks(feedbacks);
        manualResult.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        manualResult.rated(true);
        manualResult.setSubmission(programmingSubmission);
        manualResult.setExerciseId(programmingExercise.getId());

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void updateAssessmentAfterComplaint_responseKeepsTypedAutomaticFeedback() throws Exception {
        ProgrammingSubmission submissionWithComplaint = ParticipationFactory.generateProgrammingSubmission(true);
        submissionWithComplaint = programmingExerciseUtilService.addProgrammingSubmissionWithResultAndAssessor(programmingExercise, submissionWithComplaint,
                TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", AssessmentType.SEMI_AUTOMATIC, true);
        Result complainedAboutResult = submissionWithComplaint.getLatestResult();

        // stored automatic test-case feedback (typed table) on the result that is complained about
        var testCase = programmingExerciseUtilService.addTestCaseToProgrammingExercise(programmingExercise, "complaintResponseTest");
        participationUtilService.addTestCaseFeedbackToResult(complainedAboutResult, testCase, false, "typed complaint failure message");

        Complaint complaint = complaintRepo.save(new Complaint().result(complainedAboutResult).complaintText("This is not fair"));
        ComplaintResponse complaintResponse = complaintUtilService.createInitialEmptyResponse(TEST_PREFIX + "tutor2", complaint);
        complaintResponse.getComplaint().setAccepted(true);
        complaintResponse.setResponseText("accepted");

        List<Feedback> feedbacks = new ArrayList<>();
        feedbacks.add(new Feedback().credits(10.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 1"));
        final var assessmentUpdate = assessmentUpdateDTO(feedbacks, complaintResponse);

        queryInterceptor.startQueryCount();
        ProgrammingAssessmentResultDTO updatedResult = request.putWithResponseBody(
                "/api/programming/programming-submissions/" + submissionWithComplaint.getId() + "/assessment-after-complaint", assessmentUpdate,
                ProgrammingAssessmentResultDTO.class, HttpStatus.OK);

        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from test_case_feedback ")).hasSizeLessThanOrEqualTo(2);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from sca_feedback ")).hasSizeLessThanOrEqualTo(2);
        // the typed rows are copied onto the new result ...
        assertThat(testCaseFeedbackRepository.findWithTestCaseByResultIds(List.of(updatedResult.id()))).hasSize(1);
        // ... and the complaint response must expose them as synthesized views next to the manual feedback -
        // the typed collections are not serialized, so the client would otherwise lose all automatic feedback
        assertThat(updatedResult.feedbacks()).anySatisfy(feedback -> {
            assertThat(feedback.id()).isNegative();
            assertThat(feedback.detailText()).isEqualTo("typed complaint failure message");
        });
        assertThat(updatedResult.feedbacks()).anySatisfy(feedback -> assertThat(feedback.detailText()).isEqualTo("nice submission 1"));
    }

    /**
     * The whole flow of a complaint about an automatic result: the complaint turns the result into the manual result of the first correction round, the answer follows as
     * the second, and the tutor who reopens the accepted complaint, which the client opens through round 1, receives the answer and not the original.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void complaintAboutAutomaticResult_reopeningTheAcceptedComplaintReturnsTheAnswer() throws Exception {
        ProgrammingSubmission submission = ParticipationFactory.generateProgrammingSubmission(true);
        submission = programmingExerciseUtilService.addProgrammingSubmission(programmingExercise, submission, TEST_PREFIX + "student3");
        programmingExercise.setAssessmentType(AssessmentType.AUTOMATIC);
        programmingExercise.setAllowComplaintsForAutomaticAssessments(true);
        programmingExercise = programmingExerciseRepository.save(programmingExercise);
        exerciseUtilService.updateExerciseDueDate(programmingExercise.getId(), ZonedDateTime.now().minusDays(2));
        exerciseUtilService.updateAssessmentDueDate(programmingExercise.getId(), ZonedDateTime.now().minusDays(1));
        Result automaticResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, ZonedDateTime.now().minusHours(2), submission);

        request.post("/api/assessment/complaints", new ComplaintRequestDTO(automaticResult.getId(), "The tests are wrong", ComplaintType.COMPLAINT, Optional.empty()),
                HttpStatus.CREATED);

        userUtilService.changeUser(TEST_PREFIX + "tutor2");
        Complaint complaint = complaintRepo.findByResultId(automaticResult.getId()).orElseThrow();
        ComplaintResponse complaintResponse = complaintUtilService.createInitialEmptyResponse(TEST_PREFIX + "tutor2", complaint);
        complaintResponse.getComplaint().setAccepted(true);
        complaintResponse.setResponseText("accepted");
        List<Feedback> feedbacks = new ArrayList<>();
        feedbacks.add(new Feedback().credits(10.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("the tests were wrong"));
        ProgrammingAssessmentResultDTO answer = request.putWithResponseBody("/api/programming/programming-submissions/" + submission.getId() + "/assessment-after-complaint",
                assessmentUpdateDTO(feedbacks, complaintResponse), ProgrammingAssessmentResultDTO.class, HttpStatus.OK);

        assertThat(resultRepository.findById(automaticResult.getId()).orElseThrow().getCorrectionRound()).as("the original is the result of the first round").isZero();
        assertThat(resultRepository.findById(answer.id()).orElseThrow().getCorrectionRound()).as("the answer follows the original").isEqualTo(1);

        // the list of complaints opens an accepted complaint through the round after the one of the result it is about
        var paramMap = new LinkedMultiValueMap<String, String>();
        paramMap.add("correction-round", "1");
        var response = request.get("/api/programming/programming-submissions/" + submission.getId() + "/lock", HttpStatus.OK, ProgrammingSubmissionForTutorAssessmentDTO.class,
                paramMap);

        assertThat(response.results()).as("exactly the answer is returned").hasSize(1);
        var returnedResult = response.results().getFirst();
        assertThat(returnedResult.id()).isEqualTo(answer.id());
        assertThat(returnedResult.correctionRound()).isEqualTo(1);
        assertThat(returnedResult.feedbacks()).anySatisfy(feedback -> assertThat(feedback.detailText()).isEqualTo("the tests were wrong"));
    }

    /**
     * A rebuild of the submission adds an automatic result that stays the latest one while its build is running. The answer to
     * the complaint still updates the result the complaint is about.
     */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void updateAssessmentAfterComplaint_whileARebuildOfTheSubmissionIsRunning(boolean hasEarlierComplaint) throws Exception {
        ProgrammingSubmission submission = ParticipationFactory.generateProgrammingSubmission(true);
        submission = programmingExerciseUtilService.addProgrammingSubmission(programmingExercise, submission, TEST_PREFIX + "student3");
        programmingExercise.setAssessmentType(AssessmentType.AUTOMATIC);
        programmingExercise.setAllowComplaintsForAutomaticAssessments(true);
        programmingExercise = programmingExerciseRepository.save(programmingExercise);
        exerciseUtilService.updateExerciseDueDate(programmingExercise.getId(), ZonedDateTime.now().minusDays(2));
        exerciseUtilService.updateAssessmentDueDate(programmingExercise.getId(), ZonedDateTime.now().minusDays(1));
        if (hasEarlierComplaint) {
            Result earlier = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, ZonedDateTime.now().minusHours(3), submission);
            earlier.setHasComplaint(true);
            resultRepository.save(earlier);
            complaintRepo.save(new Complaint().result(earlier).complaintText("Earlier complaint"));
        }
        Result automaticResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, ZonedDateTime.now().minusHours(2), submission);
        request.post("/api/assessment/complaints", new ComplaintRequestDTO(automaticResult.getId(), "The tests are wrong", ComplaintType.COMPLAINT, Optional.empty()),
                HttpStatus.CREATED);
        // the rebuild's result: automatic and without a completion date until every container of the build has finished
        Result runningRebuild = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, null, submission, false, false, 0D);
        assertThat(runningRebuild.getId()).as("the running rebuild is the latest result").isGreaterThan(automaticResult.getId());

        userUtilService.changeUser(TEST_PREFIX + "tutor2");
        Complaint complaint = complaintRepo.findByResultId(automaticResult.getId()).orElseThrow();
        ComplaintResponse complaintResponse = complaintUtilService.createInitialEmptyResponse(TEST_PREFIX + "tutor2", complaint);
        complaintResponse.getComplaint().setAccepted(true);
        complaintResponse.setResponseText("accepted");
        List<Feedback> feedbacks = new ArrayList<>();
        feedbacks.add(new Feedback().credits(10.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("the tests were wrong"));

        ProgrammingAssessmentResultDTO answer = request.putWithResponseBody("/api/programming/programming-submissions/" + submission.getId() + "/assessment-after-complaint",
                assessmentUpdateDTO(feedbacks, complaintResponse), ProgrammingAssessmentResultDTO.class, HttpStatus.OK);

        assertThat(answer.feedbacks()).anySatisfy(feedback -> assertThat(feedback.detailText()).isEqualTo("the tests were wrong"));
        assertThat(resultRepository.findById(runningRebuild.getId())).as("the running rebuild is left as it is").isPresent()
                .hasValueSatisfying(result -> assertThat(result.getCompletionDate()).isNull());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void updateAssessmentAfterComplaint_feedbackMarkedAsServerScored_creditsOutOfBounds() throws Exception {
        var testCase = programmingExerciseUtilService.addTestCaseToProgrammingExercise(programmingExercise, "testCase");
        ProgrammingSubmission programmingSubmission = ParticipationFactory.generateProgrammingSubmission(true);
        programmingSubmission = programmingExerciseUtilService.addProgrammingSubmissionWithResultAndAssessor(programmingExercise, programmingSubmission, TEST_PREFIX + "student1",
                TEST_PREFIX + "tutor1", AssessmentType.SEMI_AUTOMATIC, true);
        Result programmingAssessment = participationUtilService.addFeedbackToResult(
                new Feedback().credits(1.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("stored manual feedback"), programmingSubmission.getLatestResult());
        Complaint complaint = complaintRepo.save(new Complaint().result(programmingAssessment).complaintText("This is not fair"));
        ComplaintResponse complaintResponse = complaintUtilService.createInitialEmptyResponse(TEST_PREFIX + "tutor2", complaint);
        complaintResponse.getComplaint().setAccepted(false);
        complaintResponse.setResponseText("rejected");

        // the id of a stored feedback is kept and copied with the credits of the request, so a marker of an analysis finding does not exempt it
        Feedback relabelled = programmingAssessment.getFeedbacks().stream().filter(feedback -> feedback.getId() != null).findFirst().orElseThrow();
        relabelled.setType(FeedbackType.AUTOMATIC);
        relabelled.setText(Feedback.STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER + "forged");
        relabelled.setCredits(1000.0);
        String url = "/api/programming/programming-submissions/" + programmingSubmission.getId() + "/assessment-after-complaint";
        assertCreditsOutOfBounds(url, assessmentUpdateDTO(List.of(relabelled), complaintResponse));

        // nor does a test case reference on a stored manual feedback
        Feedback stored = programmingAssessment.getFeedbacks().stream().filter(feedback -> feedback.getId() != null).findFirst().orElseThrow();
        Feedback withTestCase = new Feedback().credits(1000.0).type(FeedbackType.MANUAL).detailText("stored manual feedback");
        withTestCase.setId(stored.getId());
        assertCreditsOutOfBounds(url, assessmentUpdateOf(List.of(ProgrammingRequests.manualFeedback(withTestCase, testCase.getId())), complaintResponse));

        // an id of zero is kept and copied as new manual feedback, so it is not exempted either
        withTestCase.setId(0L);
        assertCreditsOutOfBounds(url, assessmentUpdateOf(List.of(ProgrammingRequests.manualFeedback(withTestCase, testCase.getId())), complaintResponse));
    }

    private void assertCreditsOutOfBounds(String url, Object body) throws Exception {
        var response = request.performMvcRequest(put(url).contentType(MediaType.APPLICATION_JSON).content(request.getObjectMapper().writeValueAsString(body)))
                .andExpect(status().isBadRequest()).andReturn().getResponse();
        assertThat(request.getObjectMapper().readValue(response.getContentAsString(), Map.class)).containsEntry("errorKey", "feedbackCreditsOutOfBounds");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void updateAssessmentAfterComplaint_studentHidden() throws Exception {
        ProgrammingSubmission programmingSubmission = ParticipationFactory.generateProgrammingSubmission(true);
        programmingSubmission = programmingExerciseUtilService.addProgrammingSubmissionWithResultAndAssessor(programmingExercise, programmingSubmission, TEST_PREFIX + "student1",
                TEST_PREFIX + "tutor1", AssessmentType.SEMI_AUTOMATIC, true);
        Result programmingAssessment = programmingSubmission.getLatestResult();
        Complaint complaint = new Complaint().result(programmingAssessment).complaintText("This is not fair");

        complaintRepo.save(complaint);
        ComplaintResponse complaintResponse = complaintUtilService.createInitialEmptyResponse(TEST_PREFIX + "tutor2", complaint);
        complaintResponse.getComplaint().setAccepted(false);
        complaintResponse.setResponseText("rejected");

        List<Feedback> feedbacks = new ArrayList<>();
        feedbacks.add(new Feedback().credits(80.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 1"));
        final var assessmentUpdate = assessmentUpdateDTO(feedbacks, complaintResponse);
        ProgrammingAssessmentResultDTO updatedResult = request.putWithResponseBody(
                "/api/programming/programming-submissions/" + programmingSubmission.getId() + "/assessment-after-complaint", assessmentUpdate, ProgrammingAssessmentResultDTO.class,
                HttpStatus.OK);

        assertThat(updatedResult).as("updated result found").isNotNull();
        assertThat(updatedResult.score()).isEqualTo(80);
        // The assessor is mandatory on the response: the editor decides from it whether the current user may still
        // override the assessment.
        assertThat(updatedResult.assessor()).isNotNull();
        assertThat(updatedResult.assessor().id()).isEqualTo(userUtilService.getUserByLogin(TEST_PREFIX + "tutor2").getId());

        // Check that result and submission are properly connected
        var submissionFromDb = programmingSubmissionRepository.findByIdWithResultsFeedbacksAssessor(programmingSubmission.getId());
        var resultFromDb = resultRepository.findWithSubmissionAndFeedbackAndTeamStudentsById(programmingAssessment.getId()).orElseThrow();
        assertThat(submissionFromDb.getLatestResult().getId()).isEqualTo(updatedResult.id());
        assertThat(resultFromDb.getSubmission().getId()).isEqualTo(programmingSubmission.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void saveManualResultReplacedAfterAcceptedComplaint_badRequest() throws Exception {
        ProgrammingSubmission programmingSubmission = ParticipationFactory.generateProgrammingSubmission(true);
        programmingSubmission = programmingExerciseUtilService.addProgrammingSubmissionWithResultAndAssessor(programmingExercise, programmingSubmission, TEST_PREFIX + "student1",
                TEST_PREFIX + "tutor1", AssessmentType.SEMI_AUTOMATIC, true);
        Result originalResult = resultRepository.findByIdElseThrow(programmingSubmission.getLatestResult().getId());
        originalResult.setHasComplaint(true);
        originalResult = resultRepository.save(originalResult);
        Complaint complaint = complaintRepo.save(new Complaint().result(originalResult).complaintText("This is not fair"));
        ComplaintResponse complaintResponse = complaintUtilService.createInitialEmptyResponse(TEST_PREFIX + "instructor1", complaint);
        complaintResponse.getComplaint().setAccepted(true);
        complaintResponse.setResponseText("accepted");
        List<Feedback> feedbacks = new ArrayList<>();
        feedbacks.add(new Feedback().credits(80.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission"));
        ProgrammingAssessmentResultDTO complaintResult = request.putWithResponseBody(
                "/api/programming/programming-submissions/" + programmingSubmission.getId() + "/assessment-after-complaint", assessmentUpdateDTO(feedbacks, complaintResponse),
                ProgrammingAssessmentResultDTO.class, HttpStatus.OK);
        long participationId = programmingSubmission.getParticipation().getId();
        var staleFeedback = Map.of("detailText", "old assessment", "credits", 1, "type", "MANUAL_UNREFERENCED");
        var staleBody = Map.of("id", originalResult.getId(), "rated", true, "score", 20, "feedbacks", List.of(staleFeedback));

        request.put("/api/programming/participations/" + participationId + "/manual-results", staleBody, HttpStatus.BAD_REQUEST);

        Result originalAfterRequest = resultRepository.findByIdElseThrow(originalResult.getId());
        assertThat(originalAfterRequest.getScore()).as("the replaced result keeps its score").isEqualTo(originalResult.getScore());
        assertThat(originalAfterRequest.getCompletionDate().toInstant()).isEqualTo(originalResult.getCompletionDate().toInstant());
        Result counted = resultRepository.findAllBySubmissionParticipationIdOrderByCompletionDateDesc(participationId).getFirst();
        assertThat(counted.getId()).as("the result of the accepted complaint still counts").isEqualTo(complaintResult.id());
        assertThat(counted.getScore()).isEqualTo(80.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void updateAssessmentAfterComplaint_rejectsResponseForAnotherSubmission() throws Exception {
        var otherSubmission = programmingExerciseUtilService.addProgrammingSubmissionWithResultAndAssessor(programmingExercise,
                ParticipationFactory.generateProgrammingSubmission(true), TEST_PREFIX + "student3", TEST_PREFIX + "tutor1", AssessmentType.SEMI_AUTOMATIC, true);
        Complaint complaint = complaintRepo.save(new Complaint().result(otherSubmission.getLatestResult()).complaintText("Check the score"));
        ComplaintResponse response = complaintUtilService.createInitialEmptyResponse(TEST_PREFIX + "tutor2", complaint);
        response.getComplaint().setAccepted(true);
        response.setResponseText("accepted");

        request.putWithResponseBody("/api/programming/programming-submissions/" + programmingSubmission.getId() + "/assessment-after-complaint",
                assessmentUpdateDTO(List.of(), response), ProgrammingAssessmentResultDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void updateAssessmentAfterComplaint_withoutAnyResult_returnsBadRequest() throws Exception {
        ProgrammingSubmission submission = programmingExerciseUtilService.addProgrammingSubmission(programmingExercise, ParticipationFactory.generateProgrammingSubmission(true),
                TEST_PREFIX + "student3");
        var update = new ProgrammingAssessmentUpdateDTO(List.of(), null, null);
        request.putWithResponseBody("/api/programming/programming-submissions/" + submission.getId() + "/assessment-after-complaint", update, ProgrammingAssessmentResultDTO.class,
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void updateAssessmentAfterComplaint_automaticAssessment_forbidden() throws Exception {
        programmingExercise.setAssessmentType(AssessmentType.AUTOMATIC);
        programmingExerciseRepository.save(programmingExercise);
        Result programmingAssessment = programmingSubmission.getLatestResult();
        Complaint complaint = new Complaint().result(programmingAssessment).complaintText("This is not fair");

        complaintRepo.save(complaint);

        ComplaintResponse complaintResponse = new ComplaintResponse().complaint(complaint.accepted(false)).responseText("rejected");
        final var assessmentUpdate = assessmentUpdateDTO(new ArrayList<>(), complaintResponse);

        request.putWithResponseBody("/api/programming/programming-submissions/" + programmingSubmission.getId() + "/assessment-after-complaint", assessmentUpdate,
                ProgrammingAssessmentResultDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void updateAssessmentAfterComplaint_dueDateNotPassed_forbidden() throws Exception {
        programmingExercise.setBuildAndTestStudentSubmissionsAfterDueDate(ZonedDateTime.now().plusDays(1));
        programmingExerciseRepository.save(programmingExercise);
        Result programmingAssessment = programmingSubmission.getLatestResult();
        Complaint complaint = new Complaint().result(programmingAssessment).complaintText("This is not fair");

        complaintRepo.save(complaint);

        ComplaintResponse complaintResponse = new ComplaintResponse().complaint(complaint.accepted(false)).responseText("rejected");
        final var assessmentUpdate = assessmentUpdateDTO(new ArrayList<>(), complaintResponse);

        request.putWithResponseBody("/api/programming/programming-submissions/" + programmingSubmission.getId() + "/assessment-after-complaint", assessmentUpdate,
                ProgrammingAssessmentResultDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void updateAssessmentAfterComplaint_sameAsAssessor_forbidden() throws Exception {
        Result programmingAssessment = programmingSubmission.getLatestResult();
        Complaint complaint = new Complaint().result(programmingAssessment).complaintText("This is not fair");

        complaintRepo.save(complaint);

        ComplaintResponse complaintResponse = complaintUtilService.createInitialEmptyResponse(TEST_PREFIX + "tutor2", complaint);
        complaintResponse.getComplaint().setAccepted(false);
        complaintResponse.setResponseText("rejected");

        final var assessmentUpdate = assessmentUpdateDTO(List.of(new Feedback()), complaintResponse);

        request.putWithResponseBody("/api/programming/programming-submissions/" + programmingSubmission.getId() + "/assessment-after-complaint", assessmentUpdate,
                ProgrammingAssessmentResultDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void testOverrideAssessment_submitOtherTutorForbidden() throws Exception {
        overrideAssessment(HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testOverrideAssessment_submitInstructorPossible() throws Exception {
        overrideAssessment(HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testOverrideAssessment_submitSameTutorPossible() throws Exception {
        overrideAssessment(HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void testOverrideAssessment_submitOtherTutorAfterAssessmentDueDateForbidden() throws Exception {
        assessmentDueDatePassed();
        overrideAssessment(HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testOverrideAssessment_submitInstructorAfterAssessmentDueDatePossible() throws Exception {
        assessmentDueDatePassed();
        overrideAssessment(HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testOverrideAssessment_submitSameTutorAfterAssessmentDueDateForbidden() throws Exception {
        assessmentDueDatePassed();
        overrideAssessment(HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testOverrideAssessment_submitSameTutorNoAssessmentDueDatePossible() throws Exception {
        exerciseUtilService.updateAssessmentDueDate(programmingExercise.getId(), null);
        overrideAssessment(HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void programmingExerciseManualResult_noManualReviewsAllowed_forbidden() throws Exception {
        request.put("/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results", ProgrammingRequests.manualResult(manualResult),
                HttpStatus.FORBIDDEN);
        request.put("/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results?submit=true",
                ProgrammingRequests.manualResult(manualResult), HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void programmingExerciseManualResult_submissionNotModified() throws Exception {
        ProgrammingSubmission newSubmission = new ProgrammingSubmission().commitHash("asdf");
        manualResult.setSubmission(newSubmission);
        request.put("/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results", ProgrammingRequests.manualResult(manualResult),
                HttpStatus.OK);
        var submission = programmingSubmissionRepository.findByIdWithResultsFeedbacksAssessor(programmingExerciseStudentParticipation.getSubmissions().iterator().next().getId());
        String commitHash = submission.getCommitHash();

        assertThat(commitHash).isEqualToIgnoringCase("123");
        assertThat(submission.getLatestResult()).isNotNull();
        assertThat(submission.getLatestResult().getScore()).isEqualTo(manualResult.getScore());

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createManualProgrammingExerciseResult_save() throws Exception {
        ProgrammingAssessmentResultDTO response = request.putWithResponseBody(
                "/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results", ProgrammingRequests.manualResult(manualResult),
                ProgrammingAssessmentResultDTO.class, HttpStatus.OK);

        // the automatic feedback the lock copied into the manual result is written by the server and kept
        assertThat(response.feedbacks()).hasSize(manualResult.getFeedbacks().size() + 1);
        assertThatStoredResultBelongsToParticipation(response.id(), programmingExerciseStudentParticipation.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createManualProgrammingExerciseResult_keepsEmptyDetailTextInResponses() throws Exception {
        var submission = createSubmissionWithAutomaticPolicyFeedback();
        String lockUrl = "/api/programming/programming-submissions/" + submission.getId() + "/lock";
        request.get(lockUrl, HttpStatus.OK, ProgrammingSubmissionForTutorAssessmentDTO.class);
        // A title without a description: the empty detail text tells the client that text is a title, not a legacy comment.
        var titledFeedback = new ProgrammingManualFeedbackDTO(null, "Encapsulation", "", false, null, 1.0, null, FeedbackType.MANUAL_UNREFERENCED, null, null, null, null, null);
        var body = new ProgrammingManualResultRequestDTO(null, 1.0, null, true, List.of(titledFeedback), null);

        var savedResult = request.putWithResponseBody("/api/programming/participations/" + submission.getParticipation().getId() + "/manual-results", body,
                ProgrammingAssessmentResultDTO.class, HttpStatus.OK);
        var loadedResult = request.get(lockUrl, HttpStatus.OK, ProgrammingSubmissionForTutorAssessmentDTO.class).results().getFirst();

        for (var result : List.of(savedResult, loadedResult)) {
            assertThat(result.feedbacks()).filteredOn(feedback -> feedback.type() == FeedbackType.MANUAL_UNREFERENCED).singleElement().satisfies(feedback -> {
                assertThat(feedback.text()).isEqualTo("Encapsulation");
                assertThat(feedback.detailText()).isNotNull().isEmpty();
            });
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createManualProgrammingExerciseResult_submit() throws Exception {
        ProgrammingAssessmentResultDTO response = request.putWithResponseBody(
                "/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results?submit=true",
                ProgrammingRequests.manualResult(manualResult), ProgrammingAssessmentResultDTO.class, HttpStatus.OK);

        assertThatStoredResultBelongsToParticipation(response.id(), programmingExerciseStudentParticipation.getId());
        // the automatic feedback the lock copied into the manual result is written by the server and kept
        assertThat(response.feedbacks()).hasSize(manualResult.getFeedbacks().size() + 1);
        assertThat(response.rated()).isTrue();
        var now = ZonedDateTime.now();
        assertThat(response.completionDate()).isBetween(now.minusSeconds(1), now.plusSeconds(1));

        CourseAssessmentDashboardDTO dashboard = request.get(
                "/api/course/courses/" + programmingExercise.getCourseViaExerciseGroupOrCourseMember().getId() + "/for-assessment-dashboard", HttpStatus.OK,
                CourseAssessmentDashboardDTO.class);
        CourseAssessmentDashboardDTO.AssessmentExerciseDTO exercise = dashboard.exercises().iterator().next();
        assertThat(exercise.numberOfAssessmentsOfCorrectionRounds()).hasSize(1);
        assertThat(exercise.numberOfAssessmentsOfCorrectionRounds().getFirst().inTime()).isEqualTo(1L);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createManualProgrammingExerciseResult_IncludedCompletelyWithBonusPointsExercise() throws Exception {
        // setting up exercise
        programmingExercise.setIncludedInOverallScore(IncludedInOverallScore.INCLUDED_COMPLETELY);
        programmingExercise.setMaxPoints(10.0);
        programmingExercise.setBonusPoints(10.0);
        programmingExercise = programmingExerciseRepository.save(programmingExercise);
        manualResult.getSubmission().getParticipation().setExercise(programmingExercise);

        // setting up student submission
        List<Feedback> feedbacks = new ArrayList<>();
        addAssessmentFeedbackAndCheckScore(feedbacks, 0.0, 0D);
        addAssessmentFeedbackAndCheckScore(feedbacks, -1.0, 0D);
        addAssessmentFeedbackAndCheckScore(feedbacks, 1.0, 0D);
        addAssessmentFeedbackAndCheckScore(feedbacks, 5.0, 50D);
        addAssessmentFeedbackAndCheckScore(feedbacks, 5.0, 100D);
        addAssessmentFeedbackAndCheckScore(feedbacks, 5.0, 150D);
        addAssessmentFeedbackAndCheckScore(feedbacks, 5.0, 200D);
        addAssessmentFeedbackAndCheckScore(feedbacks, 5.0, 200D);

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createManualProgrammingExerciseResult_IncludedCompletelyWithoutBonusPointsExercise() throws Exception {
        // setting up exercise
        programmingExercise.setIncludedInOverallScore(IncludedInOverallScore.INCLUDED_COMPLETELY);
        programmingExercise.setMaxPoints(10.0);
        programmingExercise.setBonusPoints(0.0);
        programmingExercise = programmingExerciseRepository.save(programmingExercise);
        manualResult.getSubmission().getParticipation().setExercise(programmingExercise);
        setupStudentSubmissions();
    }

    /**
     * Expects an exercise without bonus points to be attached to the manual result already: the points are capped with its max points
     * like in the client, so 15 awarded points of a 10-point exercise result in 100%.
     */
    private void setupStudentSubmissions() throws Exception {
        // setting up student submission
        List<Feedback> feedbacks = new ArrayList<>();
        addAssessmentFeedbackAndCheckScore(feedbacks, 0.0, 0D);
        addAssessmentFeedbackAndCheckScore(feedbacks, -1.0, 0D);
        addAssessmentFeedbackAndCheckScore(feedbacks, 1.0, 0D);
        addAssessmentFeedbackAndCheckScore(feedbacks, 5.0, 50D);
        addAssessmentFeedbackAndCheckScore(feedbacks, 5.0, 100D);
        addAssessmentFeedbackAndCheckScore(feedbacks, 5.0, 100D);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createManualProgrammingExerciseResult_IncludedAsBonusExercise() throws Exception {
        // setting up exercise
        programmingExercise.setIncludedInOverallScore(IncludedInOverallScore.INCLUDED_AS_BONUS);
        programmingExercise.setMaxPoints(10.0);
        programmingExercise.setBonusPoints(0.0);
        programmingExercise = programmingExerciseRepository.save(programmingExercise);
        manualResult.getSubmission().getParticipation().setExercise(programmingExercise);
        // setting up student submission
        setupStudentSubmissions();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createManualProgrammingExerciseResult_NotIncludedExercise() throws Exception {
        // setting up exercise
        programmingExercise.setIncludedInOverallScore(IncludedInOverallScore.NOT_INCLUDED);
        programmingExercise.setMaxPoints(10.0);
        programmingExercise.setBonusPoints(0.0);
        programmingExercise = programmingExerciseRepository.save(programmingExercise);
        manualResult.getSubmission().getParticipation().setExercise(programmingExercise);
        // setting up student submission
        setupStudentSubmissions();
    }

    private void addAssessmentFeedbackAndCheckScore(List<Feedback> feedbacks, Double pointsAwarded, Double expectedScore) throws Exception {
        feedbacks.add(new Feedback().credits(pointsAwarded).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 1"));
        manualResult.setFeedbacks(feedbacks);
        double points = manualResult.calculateTotalPointsForProgrammingExercises(Map.of());
        var score = (points / programmingExercise.getMaxPoints()) * 100.0;
        manualResult.score(score);
        manualResult.rated(true);
        queryInterceptor.startQueryCount();
        ProgrammingAssessmentResultDTO response = request.putWithResponseBody(
                "/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results?submit=true",
                ProgrammingRequests.manualResult(manualResult), ProgrammingAssessmentResultDTO.class, HttpStatus.OK);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from long_feedback_text ")).hasSizeLessThanOrEqualTo(1);
        // One draft write and one completion update after the delivery read. No feedback graph is merged twice.
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.startsWith("update result ")).hasSizeLessThanOrEqualTo(2);
        assertThat(response.completionDate()).isNotNull();
        assertThat(resultRepository.findByIdElseThrow(response.id()).getCompletionDate()).isNotNull();
        assertThat(response.score()).isEqualTo(expectedScore, Offset.offset(offsetByTenThousandth));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createManualProgrammingExerciseResult_withResultOver100Percent() throws Exception {
        List<Feedback> feedbacks = new ArrayList<>();
        // Check that result is over 100% -> 105
        feedbacks.add(new Feedback().credits(80.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 1"));
        feedbacks.add(new Feedback().credits(25.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 2"));
        manualResult.setFeedbacks(feedbacks);
        double points = manualResult.calculateTotalPointsForProgrammingExercises(Map.of());
        // As maxScore is 100 points, 1 point is 1%
        manualResult.score(points);
        manualResult.rated(true);

        ProgrammingAssessmentResultDTO response = request.putWithResponseBody(
                "/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results?submit=true",
                ProgrammingRequests.manualResult(manualResult), ProgrammingAssessmentResultDTO.class, HttpStatus.OK);

        assertThat(response.score()).isEqualTo(105);

        // Check that result is capped to maximum of maxScore + bonus points -> 110
        manualResult.addFeedback(new Feedback().credits(25.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 3"));
        points = manualResult.calculateTotalPointsForProgrammingExercises(Map.of());
        manualResult.score(points);

        response = request.putWithResponseBody("/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results?submit=true",
                ProgrammingRequests.manualResult(manualResult), ProgrammingAssessmentResultDTO.class, HttpStatus.OK);

        assertThat(response.score()).isEqualTo(110, Offset.offset(offsetByTenThousandth));
    }

    // The exercise has 100 max points and 10 bonus points, so the highest score a client can legitimately send is 110%.
    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @CsvSource({ "-50, false", "-50, true", "-0.0001, false", "-0.0001, true", "110.0001, false", "110.0001, true", "150, false", "150, true", "99999, false", "99999, true" })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createManualProgrammingExerciseResult_scoreOutOfRange_isRejected(double score, boolean submit) throws Exception {
        long participationId = programmingExerciseStudentParticipation.getId();
        List<Double> scoresBefore = resultRepository.findAllBySubmissionParticipationIdOrderByCompletionDateDesc(participationId).stream().map(Result::getScore).toList();
        manualResult.score(score);
        manualResult.rated(true);

        request.put("/api/programming/participations/" + participationId + "/manual-results?submit=" + submit, ProgrammingRequests.manualResult(manualResult),
                HttpStatus.BAD_REQUEST);

        List<Double> scoresAfter = resultRepository.findAllBySubmissionParticipationIdOrderByCompletionDateDesc(participationId).stream().map(Result::getScore).toList();
        assertThat(scoresAfter).isEqualTo(scoresBefore);
    }

    // JSON has no token for infinity, but Jackson parses a valid number beyond the double range as infinity
    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @ValueSource(strings = { "1e400", "-1e400" })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createManualProgrammingExerciseResult_nonFiniteScore_isRejected(String score) throws Exception {
        long participationId = programmingExerciseStudentParticipation.getId();
        List<Double> scoresBefore = resultRepository.findAllBySubmissionParticipationIdOrderByCompletionDateDesc(participationId).stream().map(Result::getScore).toList();
        String body = "{\"rated\": true, \"successful\": false, \"feedbacks\": [], \"score\": " + score + "}";

        var response = request
                .performMvcRequest(put("/api/programming/participations/" + participationId + "/manual-results?submit=true").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andReturn().getResponse();

        assertThat(request.getObjectMapper().readValue(response.getContentAsString(), Map.class)).containsEntry("errorKey", "scoreOutOfRange");
        List<Double> scoresAfter = resultRepository.findAllBySubmissionParticipationIdOrderByCompletionDateDesc(participationId).stream().map(Result::getScore).toList();
        assertThat(scoresAfter).isEqualTo(scoresBefore);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @ValueSource(doubles = { 0.0, 110.0 })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createManualProgrammingExerciseResult_scoreAtBounds_isAccepted(double score) throws Exception {
        manualResult.score(score);
        manualResult.rated(true);

        ProgrammingAssessmentResultDTO response = request.putWithResponseBody(
                "/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results?submit=true",
                ProgrammingRequests.manualResult(manualResult), ProgrammingAssessmentResultDTO.class, HttpStatus.OK);

        assertThat(response.score()).isEqualTo(score, Offset.offset(offsetByTenThousandth));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createManualProgrammingExerciseResult_resultHasAutomaticFeedback() throws Exception {
        var testCase = programmingExerciseUtilService.addTestCaseToProgrammingExercise(programmingExercise, "testCase");
        List<Feedback> feedbacks = new ArrayList<>();
        feedbacks.add(new Feedback().credits(1.00).type(FeedbackType.AUTOMATIC));
        feedbacks.add(new Feedback().credits(1.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 1"));
        feedbacks.add(new Feedback().credits(1.00).detailText("nice submission 2"));
        feedbacks.add(new Feedback().credits(1.00).type(FeedbackType.MANUAL).detailText("nice submission 1").text("manual feedback"));

        manualResult.setFeedbacks(feedbacks);
        double points = manualResult.calculateTotalPointsForProgrammingExercises(Map.of());
        // As maxScore is 100 points, 1 point is 1%
        manualResult.score(points);

        ProgrammingAssessmentResultDTO response = request.putWithResponseBody(
                "/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results?submit=true",
                ProgrammingRequests.manualResult(manualResult, testCase.getId()), ProgrammingAssessmentResultDTO.class, HttpStatus.OK);

        assertThat(response.score()).isEqualTo(4);
        // The echoed automatic test-case feedback is not persisted as a manual feedback row anymore:
        // automatic test feedback lives in the typed test_case_feedback table, and incoming echoes
        // (without a stored id) are stripped before saving. The automatic feedback the lock copied into the manual result is kept.
        assertThat(response.feedbacks()).hasSize(4);
        assertThat(response.feedbacks()).noneMatch(feedback -> feedback.testCase() != null && testCase.getId().equals(feedback.testCase().id()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createManualProgrammingExerciseResult_manualResultsNotAllowed() throws Exception {
        var participation = setParticipationForProgrammingExercise(AssessmentType.AUTOMATIC);

        request.putWithResponseBody("/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results",
                ProgrammingRequests.manualResult(manualResult), ProgrammingAssessmentResultDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createManualProgrammingExerciseResult_resultPropertyMissing() throws Exception {
        Result result = new Result();
        Feedback feedback = new Feedback();

        // Result rated is missing
        request.putWithResponseBody("/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results",
                ProgrammingRequests.manualResult(result), ProgrammingAssessmentResultDTO.class, HttpStatus.BAD_REQUEST);
        result.rated(true);

        // Check that not automatically created feedbacks must have a detail text
        // Manual feedback
        result.addFeedback(feedback.type(FeedbackType.MANUAL));
        request.putWithResponseBody("/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results",
                ProgrammingRequests.manualResult(result), ProgrammingAssessmentResultDTO.class, HttpStatus.BAD_REQUEST);
        // Unreferenced feedback
        result.removeFeedback(feedback);
        result.addFeedback(feedback.type(FeedbackType.MANUAL_UNREFERENCED));
        request.putWithResponseBody("/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results",
                ProgrammingRequests.manualResult(result), ProgrammingAssessmentResultDTO.class, HttpStatus.BAD_REQUEST);
        // General feedback
        result.removeFeedback(feedback);
        result.addFeedback(feedback.type(null));
        request.putWithResponseBody("/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results",
                ProgrammingRequests.manualResult(result), ProgrammingAssessmentResultDTO.class, HttpStatus.BAD_REQUEST);

        // A feedback has no points
        result.addFeedback(feedback.credits(null));
        request.putWithResponseBody("/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results",
                ProgrammingRequests.manualResult(result), ProgrammingAssessmentResultDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void updateManualProgrammingExerciseResult() throws Exception {
        ProgrammingSubmission programmingSubmission = (ProgrammingSubmission) new ProgrammingSubmission().commitHash("abc").submitted(true).submissionDate(ZonedDateTime.now());
        programmingSubmission = programmingExerciseUtilService.addProgrammingSubmission(programmingExercise, programmingSubmission, TEST_PREFIX + "student1");
        var participation = setParticipationForProgrammingExercise(AssessmentType.SEMI_AUTOMATIC);

        resultRepository.save(manualResult);

        programmingSubmission.setParticipation(participation);
        manualResult.setSubmission(programmingSubmission);
        programmingSubmission.addResult(manualResult);

        programmingSubmissionRepository.save(programmingSubmission);

        // Result has to be manual to be updated
        manualResult.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);

        // Remove feedbacks, change text and score. Keep the "theory" feedback (+2 credits) deterministically so the asserted score below is stable.
        Feedback keptFeedback = manualResult.getFeedbacks().stream().filter(f -> "theory".equals(f.getReference())).findFirst().orElseThrow();
        manualResult.setFeedbacks(List.of(keptFeedback));
        double points = manualResult.calculateTotalPointsForProgrammingExercises(Map.of());
        manualResult.setScore(points);
        manualResult = resultRepository.save(manualResult);

        ProgrammingAssessmentResultDTO response = request.putWithResponseBody("/api/programming/participations/" + participation.getId() + "/manual-results",
                ProgrammingRequests.manualResult(manualResult), ProgrammingAssessmentResultDTO.class, HttpStatus.OK);
        assertThat(response.score()).isEqualTo(2);
        assertThatStoredResultBelongsToParticipation(response.id(), participation.getId());
        assertThat(response.feedbacks()).hasSameSizeAs(manualResult.getFeedbacks());

        // Submission in response is lazy loaded therefore, we fetch submission and check if relation is correct
        ProgrammingSubmission submissionFetch = programmingSubmissionRepository.findByIdWithResultsFeedbacksAssessor(programmingSubmission.getId());
        assertThat(response.id()).isEqualTo(submissionFetch.getLatestResult().getId());
        assertThat(submissionFetch.getId()).isEqualTo(programmingSubmission.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void updateManualProgrammingExerciseResult_newResult() throws Exception {
        ProgrammingSubmission programmingSubmission = (ProgrammingSubmission) new ProgrammingSubmission().commitHash("abc").submitted(true).submissionDate(ZonedDateTime.now());
        programmingExerciseUtilService.addProgrammingSubmission(programmingExercise, programmingSubmission, TEST_PREFIX + "student1");

        programmingSubmission.setParticipation(programmingExerciseStudentParticipation);
        manualResult.setSubmission(programmingSubmission);

        // Remove feedbacks, change text and score. Keep the "theory" feedback deterministically; this test only asserts size, but a stable
        // selection avoids flakes if other parts of the response start depending on the kept feedback.
        Feedback keptFeedback = manualResult.getFeedbacks().stream().filter(f -> "theory".equals(f.getReference())).findFirst().orElseThrow();
        manualResult.setFeedbacks(List.of(keptFeedback));
        manualResult.setScore(77D);
        manualResult.rated(true);

        ProgrammingAssessmentResultDTO response = request.putWithResponseBody(
                "/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results", ProgrammingRequests.manualResult(manualResult),
                ProgrammingAssessmentResultDTO.class, HttpStatus.OK);
        assertThatStoredResultBelongsToParticipation(response.id(), programmingExerciseStudentParticipation.getId());
        // the automatic feedback the lock copied into the manual result is written by the server and kept
        assertThat(response.feedbacks()).hasSize(manualResult.getFeedbacks().size() + 1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void updateManualProgrammingExerciseResult_addFeedbackAfterManualLongFeedback() throws Exception {
        List<Feedback> feedbacks = new ArrayList<>();
        var manualLongFeedback = new Feedback().credits(1.00).type(FeedbackType.MANUAL_UNREFERENCED);
        manualLongFeedback.setDetailText("abc".repeat(5000));
        feedbacks.add(manualLongFeedback);

        manualResult = setUpManualResultForUpdate(feedbacks);

        // Overwrite the previous assessment with additional feedback.
        manualResult.addFeedback(new Feedback().credits(1.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 1"));
        double points = manualResult.calculateTotalPointsForProgrammingExercises(Map.of());
        manualResult.setScore(points);
        ProgrammingAssessmentResultDTO response = request.putWithResponseBody(
                "/api/programming/participations/" + manualResult.getSubmission().getParticipation().getId() + "/manual-results", ProgrammingRequests.manualResult(manualResult),
                ProgrammingAssessmentResultDTO.class, HttpStatus.OK);

        var savedAutomaticLongFeedback = response.feedbacks().stream().filter(ProgrammingAssessmentFeedbackDTO::hasLongFeedbackText).findFirst().orElse(null);

        assertThat(savedAutomaticLongFeedback).isNotNull();

        assertThat(response.score()).isEqualTo(2);
        assertThat(response.feedbacks()).anySatisfy(feedback -> {
            assertThat(feedback.hasLongFeedbackText()).isTrue();
            assertThat(feedback.type()).isEqualTo(FeedbackType.MANUAL_UNREFERENCED);
        });
        assertThat(savedAutomaticLongFeedback.detailText()).isEqualTo(manualLongFeedback.getDetailText());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void updateManualProgrammingExerciseResult_responseKeepsTypedAutomaticFeedback() throws Exception {
        List<Feedback> feedbacks = new ArrayList<>();
        feedbacks.add(new Feedback().credits(1.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 1"));
        manualResult = setUpManualResultForUpdate(feedbacks);

        // stored automatic test-case feedback (typed table) on the manual result being updated
        var testCase = programmingExerciseUtilService.addTestCaseToProgrammingExercise(programmingExercise, "typedResponseTest");
        participationUtilService.addTestCaseFeedbackToResult(manualResult, testCase, false, "typed failure message");

        // the manual result hangs on its own participation (created by the update helper) - target that one
        long participationId = manualResult.getSubmission().getParticipation().getId();

        // the draft-save response must expose the automatic feedback as synthesized views - the typed
        // collections are not serialized, so the client would otherwise lose all automatic feedback
        ProgrammingAssessmentResultDTO saveResponse = request.putWithResponseBody("/api/programming/participations/" + participationId + "/manual-results",
                ProgrammingRequests.manualResult(manualResult), ProgrammingAssessmentResultDTO.class, HttpStatus.OK);
        // the save must also preserve the stored typed rows themselves
        assertThat(testCaseFeedbackRepository.findWithTestCaseByResultIds(List.of(saveResponse.id()))).hasSize(1);
        assertThat(saveResponse.feedbacks()).anySatisfy(feedback -> {
            assertThat(feedback.id()).isNegative();
            assertThat(feedback.detailText()).isEqualTo("typed failure message");
        });

        // same guarantee for the submit response
        ProgrammingAssessmentResultDTO submitResponse = request.putWithResponseBody("/api/programming/participations/" + participationId + "/manual-results?submit=true",
                ProgrammingRequests.manualResult(manualResult), ProgrammingAssessmentResultDTO.class, HttpStatus.OK);
        assertThat(submitResponse.feedbacks()).anySatisfy(feedback -> {
            assertThat(feedback.id()).isNegative();
            assertThat(feedback.detailText()).isEqualTo("typed failure message");
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void shouldKeepExistingLongFeedbackWhenSavingAnAssessment(boolean submit) throws Exception {
        var manualLongFeedback = new Feedback().credits(0.0);
        var longText = "abc".repeat(5000);
        manualLongFeedback.setDetailText(longText);
        var result = new Result().feedbacks(List.of(manualLongFeedback)).score(0.0);
        result.setRated(true);
        result.setExerciseId(programmingExercise.getId());
        // the endpoint writes the latest manual result of the participation, and only feedback of that result may be sent
        result.setSubmission(programmingExerciseStudentParticipation.getSubmissions().iterator().next());
        result.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        result.setAssessor(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        result = resultRepository.save(result);

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("submit", String.valueOf(submit));
        var savedResult = request.putWithResponseBodyAndParams("/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results",
                ProgrammingRequests.manualResult(result), ProgrammingAssessmentResultDTO.class, HttpStatus.OK, params);

        var longFeedbackText = longFeedbackTextRepository.findByFeedbackId(savedResult.feedbacks().getFirst().id());
        assertThat(longFeedbackText).isPresent();
        assertThat(longFeedbackText.get().getText()).isEqualTo(longText);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void shouldUpdateUnreferencedLongFeedbackWhenSavingAnAssessment(boolean submit) throws Exception {
        var manualLongFeedback = new Feedback().credits(0.0).type(FeedbackType.MANUAL_UNREFERENCED);
        var longText = "abc".repeat(5000);
        manualLongFeedback.setDetailText(longText);
        var result = new Result().feedbacks(List.of(manualLongFeedback)).score(0.0).rated(true);
        result.setExerciseId(programmingExercise.getId());
        // the endpoint writes the latest manual result of the participation, and only feedback of that result may be sent
        result.setSubmission(programmingExerciseStudentParticipation.getSubmissions().iterator().next());
        result.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        result.setAssessor(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        result = resultRepository.save(result);

        var newLongText = "def".repeat(5000);
        manualLongFeedback = result.getFeedbacks().iterator().next();

        // The actual complete longtext is still stored in the detailText field when the result is sent from the client
        var detailText = Feedback.class.getDeclaredField("detailText");
        detailText.setAccessible(true);
        detailText.set(manualLongFeedback, newLongText);

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("submit", String.valueOf(submit));
        var savedResult = request.putWithResponseBodyAndParams("/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results",
                ProgrammingRequests.manualResult(result), ProgrammingAssessmentResultDTO.class, HttpStatus.OK, params);

        var longFeedbackText = longFeedbackTextRepository.findByFeedbackId(savedResult.feedbacks().getFirst().id());
        assertThat(longFeedbackText).isPresent();
        assertThat(longFeedbackText.get().getText()).isEqualTo(newLongText);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void updateManualProgrammingExerciseResult_addFeedbackAfterAutomaticLongFeedback() throws Exception {
        var testCase = programmingExerciseUtilService.addTestCaseToProgrammingExercise(programmingExercise, "testCase");

        List<Feedback> feedbacks = new ArrayList<>();
        var automaticLongFeedback = new Feedback().credits(1.00).type(FeedbackType.AUTOMATIC);
        automaticLongFeedback.setDetailText("abc".repeat(5000));
        automaticLongFeedback.setText("abc");
        feedbacks.add(automaticLongFeedback);

        manualResult = setUpManualResultForUpdate(feedbacks);

        // Overwrite the previous assessment with additional feedback.
        manualResult.addFeedback(new Feedback().credits(1.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 1"));
        double points = manualResult.calculateTotalPointsForProgrammingExercises(Map.of());
        manualResult.setScore(points);
        ProgrammingAssessmentResultDTO response = request.putWithResponseBody(
                "/api/programming/participations/" + manualResult.getSubmission().getParticipation().getId() + "/manual-results",
                ProgrammingRequests.manualResult(manualResult, testCase.getId()), ProgrammingAssessmentResultDTO.class, HttpStatus.OK);

        var savedAutomaticLongFeedback = response.feedbacks().stream().filter(ProgrammingAssessmentFeedbackDTO::hasLongFeedbackText).findFirst().orElse(null);

        assertThat(savedAutomaticLongFeedback).isNotNull();

        assertThat(response.score()).isEqualTo(2);
        assertThat(response.feedbacks()).anySatisfy(feedback -> {
            assertThat(feedback.type()).isEqualTo(FeedbackType.AUTOMATIC);
            assertThat(feedback.hasLongFeedbackText()).isTrue();
        });
        assertThat(savedAutomaticLongFeedback.detailText()).isEqualTo(automaticLongFeedback.getDetailText());
    }

    private Result setUpManualResultForUpdate(List<Feedback> feedbacks) {
        ProgrammingSubmission programmingSubmission = (ProgrammingSubmission) new ProgrammingSubmission().commitHash("abc").submitted(true).submissionDate(ZonedDateTime.now());
        programmingSubmission = programmingExerciseUtilService.addProgrammingSubmission(programmingExercise, programmingSubmission, TEST_PREFIX + "student1");
        var participation = setParticipationForProgrammingExercise(AssessmentType.SEMI_AUTOMATIC);

        resultRepository.save(manualResult);

        programmingSubmission.setParticipation(participation);
        manualResult.setSubmission(programmingSubmission);
        programmingSubmission.addResult(manualResult);

        programmingSubmissionRepository.save(programmingSubmission);

        // Result has to be manual to be updated
        manualResult.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);

        // Remove feedbacks, change text and score.
        manualResult.setFeedbacks(feedbacks);
        double points = manualResult.calculateTotalPointsForProgrammingExercises(Map.of());
        manualResult.setScore(points);
        return resultRepository.save(manualResult);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void cancelAssessmentRejectsTemplateAndSolutionSubmissionsWithoutMutation(boolean solution) throws Exception {
        var exercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(programmingExercise.getId());
        var participation = solution ? exercise.getSolutionParticipation() : exercise.getTemplateParticipation();
        ProgrammingSubmission submission = programmingExerciseUtilService.createProgrammingSubmission(participation, false);
        assertThat(submission.getParticipation()).isNotInstanceOf(StudentParticipation.class);
        request.put("/api/programming/programming-submissions/" + submission.getId() + "/cancel-assessment", null, HttpStatus.FORBIDDEN);
        Submission stored = submissionRepository.findByIdWithResultsElseThrow(submission.getId());
        assertThat(stored.getParticipation().getId()).isEqualTo(participation.getId());
        assertThat(stored.getResults()).isEmpty();
        assertThat(((ProgrammingSubmission) stored).getCommitHash()).isEqualTo(submission.getCommitHash());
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
    void testSaveAssessmentNote() throws Exception {
        AssessmentNote assessmentNote = new AssessmentNote();
        assessmentNote.setNote("note");
        manualResult.setAssessmentNote(assessmentNote);

        User user = userTestRepository.getUser();
        manualResult.setAssessor(user);

        var savedResult = request.putWithResponseBody("/api/programming/participations/" + manualResult.getSubmission().getParticipation().getId() + "/manual-results",
                ProgrammingRequests.manualResult(manualResult), ProgrammingAssessmentResultDTO.class, HttpStatus.OK);
        manualResult = resultRepository.findByIdWithEagerSubmissionAndFeedbackAndAssessmentNoteElseThrow(savedResult.id());
        assessmentNote = manualResult.getAssessmentNote();
        assertThat(assessmentNote.getCreatedDate()).isNotNull();
        assertThat(assessmentNote.getLastModifiedDate()).isNotNull();
    }

    /**
     * The manual-results response carries the assessment only — no submission and no participation. Their link is
     * therefore asserted against the database rather than against the response body.
     */
    private void assertThatStoredResultBelongsToParticipation(Long resultId, Long participationId) {
        var storedResult = resultRepository.findByIdElseThrow(resultId);
        assertThat(storedResult.getSubmission()).isNotNull();
        assertThat(storedResult.getSubmission().getParticipation().getId()).isEqualTo(participationId);
    }

    /**
     * The regression this test exists for: the tutor editor loads the locked assessment, concatenates referenced,
     * unreferenced AND automatic feedback, and PUTs the whole list back. The save replaces {@code Result.feedbacks}
     * (cascade ALL + orphanRemoval), so any part of an automatic feedback the response/request pair cannot express is
     * deleted — most importantly its test-case reference.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void echoingTheLockedAssessmentBackKeepsAutomaticFeedbackTestCaseLinks() throws Exception {
        var testCase = programmingExerciseUtilService.addTestCaseToProgrammingExercise(programmingExercise, "echoedTestCase");
        var participation = setParticipationForProgrammingExercise(AssessmentType.SEMI_AUTOMATIC);
        var latestCommitHash = gitService.getLastCommitHash(participation.getVcsRepositoryUri());
        var submission = programmingExerciseUtilService.createProgrammingSubmission(participation, true, latestCommitHash);
        var automaticResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, ZonedDateTime.now().minusHours(2), submission);
        // The automatic feedback lives in the typed table; locking copies it and the endpoints synthesize the views.
        participationUtilService.addTestCaseFeedbackToResult(automaticResult, testCase, false, "failed");

        // 1. the editor loads the assessment
        var lockedSubmission = request.get("/api/programming/programming-submissions/" + submission.getId() + "/lock", HttpStatus.OK,
                ProgrammingSubmissionForTutorAssessmentDTO.class);
        var lockedResult = latestResultOf(lockedSubmission);
        assertThat(lockedResult.feedbacks()).hasSize(1);
        var loadedAutomaticFeedback = lockedResult.feedbacks().getFirst();
        assertThat(loadedAutomaticFeedback.testCase()).as("the loaded automatic feedback carries its test case").isNotNull();
        assertThat(loadedAutomaticFeedback.testCase().id()).isEqualTo(testCase.getId());

        // 2. the editor echoes it back with one new unreferenced tutor feedback added
        request.put("/api/programming/participations/" + participation.getId() + "/manual-results?submit=true", echoWithNewFeedback(lockedResult, 3D), HttpStatus.OK);

        // 3. fresh-session assert: the echoed synthesized views were not persisted as feedback rows, and the typed
        // automatic feedback row survived the save with its test-case foreign key
        var storedResult = resultRepository.findByIdWithEagerSubmissionAndFeedbackAndAssessmentNoteElseThrow(lockedResult.id());
        assertThat(storedResult.getFeedbacks()).hasSize(1);
        assertThat(storedResult.getFeedbacks().iterator().next().getType()).isEqualTo(FeedbackType.MANUAL_UNREFERENCED);
        var storedTypedFeedback = testCaseFeedbackRepository.findWithTestCaseByResultIds(List.of(lockedResult.id()));
        assertThat(storedTypedFeedback).hasSize(1);
        assertThat(storedTypedFeedback.getFirst().getTestCase()).as("the automatic feedback kept its test case after the echo").isNotNull();
        assertThat(storedTypedFeedback.getFirst().getTestCase().getId()).isEqualTo(testCase.getId());
    }

    /**
     * Saving a manual result replaces its feedback with the list in the request body, so a feedback id must belong to the result that is written.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void saveManualResultRejectsFeedbackOfAnotherResult() throws Exception {
        ProgrammingSubmission otherSubmission = programmingExerciseUtilService.addProgrammingSubmissionWithResultAndAssessor(programmingExercise,
                ParticipationFactory.generateProgrammingSubmission(true), TEST_PREFIX + "student3", TEST_PREFIX + "tutor2", AssessmentType.SEMI_AUTOMATIC, true);
        Result otherResult = otherSubmission.getLatestResult();
        Feedback otherFeedback = new Feedback().credits(1.0).type(FeedbackType.MANUAL_UNREFERENCED);
        otherFeedback.setDetailText("detail of the other result");
        participationUtilService.addFeedbackToResult(otherFeedback, otherResult);

        var feedbackOfOtherResult = new ProgrammingManualFeedbackDTO(otherFeedback.getId(), "text", "detail", false, null, 1.0, true, FeedbackType.MANUAL_UNREFERENCED, null, null,
                null, null, null);
        var body = new ProgrammingManualResultRequestDTO(null, 50.0, null, true, List.of(feedbackOfOtherResult), null);
        request.put("/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results", body, HttpStatus.BAD_REQUEST);

        Result reloaded = resultRepository.findDistinctWithFeedbackBySubmissionId(otherSubmission.getId()).orElseThrow();
        assertThat(reloaded.getId()).isEqualTo(otherResult.getId());
        assertThat(reloaded.getFeedbacks()).extracting(Feedback::getDetailText).contains("detail of the other result");
    }

    /**
     * A submission can hold several manual results, e.g. left behind by two overlapping lock requests. The lock itself no longer creates a second result for a correction
     * round that is taken, but such results exist in the database. The editor loads the one with the lowest id and posts its feedback, including the automatic submission
     * policy feedback copied by the lock, so the save has to write the loaded result and not the most recent one.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void submitLoadedAssessmentWhenTheSubmissionHasSeveralManualResults() throws Exception {
        var submission = createSubmissionWithAutomaticPolicyFeedback();

        var loadedResult = lockAndGetManualResult(submission.getId());
        Result concurrentResult = addSecondManualResultWithPolicyFeedback(submission);
        assertThat(concurrentResult.getId()).isGreaterThan(loadedResult.id());

        // opening the assessment again loads the same result
        var reloadedResult = lockAndGetManualResult(submission.getId());
        assertThat(reloadedResult.id()).isEqualTo(loadedResult.id());
        var loadedPolicyFeedback = reloadedResult.feedbacks().stream().filter(feedback -> feedback.type() == FeedbackType.AUTOMATIC).findFirst().orElseThrow();

        submitEchoedAssessment(submission.getParticipation().getId(), reloadedResult, HttpStatus.OK);

        var storedResult = resultRepository.findByIdWithEagerFeedbacksElseThrow(loadedResult.id());
        assertThat(storedResult.getCompletionDate()).isNotNull();
        assertThat(storedResult.getFeedbacks()).extracting(Feedback::getType).containsExactlyInAnyOrder(FeedbackType.AUTOMATIC, FeedbackType.MANUAL_UNREFERENCED);
        assertThat(storedResult.getFeedbacks()).filteredOn(feedback -> feedback.getType() == FeedbackType.AUTOMATIC).extracting(Feedback::getId)
                .containsExactly(loadedPolicyFeedback.id());
        var untouchedResult = resultRepository.findByIdWithEagerFeedbacksElseThrow(concurrentResult.getId());
        assertThat(untouchedResult.getCompletionDate()).isNull();
        assertThat(untouchedResult.getFeedbacks()).extracting(Feedback::getType).containsExactly(FeedbackType.AUTOMATIC);
    }

    /**
     * A new build during the assessment replaces the automatic feedback rows of the manual result, so the ids the editor loaded no longer exist. The automatic
     * feedback is written by the server, so the stored rows are kept and the outdated ids in the request are ignored.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void submitLoadedAssessmentAfterANewBuildReplacedTheAutomaticFeedback() throws Exception {
        var submission = createSubmissionWithAutomaticPolicyFeedback();
        var loadedResult = lockAndGetManualResult(submission.getId());

        // what a new build does to the automatic feedback rows of the manual result
        var storedResult = resultRepository.findByIdWithEagerFeedbacksElseThrow(loadedResult.id());
        storedResult.getFeedbacks().removeIf(feedback -> feedback.getType() == FeedbackType.AUTOMATIC);
        storedResult = resultRepository.save(storedResult);
        var newPolicyFeedback = participationUtilService.addFeedbackToResult(policyFeedback(-2.0), storedResult).getFeedbacks().iterator().next();

        submitEchoedAssessment(submission.getParticipation().getId(), loadedResult, HttpStatus.OK);

        var submittedResult = resultRepository.findByIdWithEagerFeedbacksElseThrow(loadedResult.id());
        assertThat(submittedResult.getCompletionDate()).isNotNull();
        assertThat(submittedResult.getFeedbacks()).extracting(Feedback::getType).containsExactlyInAnyOrder(FeedbackType.AUTOMATIC, FeedbackType.MANUAL_UNREFERENCED);
        assertThat(submittedResult.getFeedbacks()).filteredOn(feedback -> feedback.getType() == FeedbackType.AUTOMATIC).extracting(Feedback::getId)
                .containsExactly(newPolicyFeedback.getId());
    }

    /**
     * Writing the loaded result must not open a way to write feedback rows or results the tutor did not load: a feedback id of another manual result of the same
     * participation and a result id of another participation are both rejected.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void submitLoadedAssessmentRejectsFeedbackAndResultsItDoesNotOwn() throws Exception {
        var submission = createSubmissionWithAutomaticPolicyFeedback();
        var loadedResult = lockAndGetManualResult(submission.getId());
        Result concurrentResult = addSecondManualResultWithPolicyFeedback(submission);
        Long foreignFeedbackId = concurrentResult.getFeedbacks().iterator().next().getId();
        long participationId = submission.getParticipation().getId();
        String url = "/api/programming/participations/" + participationId + "/manual-results?submit=true";

        var feedbackOfOtherResult = new ProgrammingManualFeedbackDTO(foreignFeedbackId, "text", "detail", false, null, 1.0, true, FeedbackType.MANUAL_UNREFERENCED, null, null,
                null, null, null);
        request.put(url, new ProgrammingManualResultRequestDTO(loadedResult.id(), 1.0, null, true, List.of(feedbackOfOtherResult), null), HttpStatus.BAD_REQUEST);

        var newFeedback = new ProgrammingManualFeedbackDTO(null, null, "detail", false, null, 1.0, true, FeedbackType.MANUAL_UNREFERENCED, null, null, null, null, null);
        long resultOfOtherParticipation = programmingExerciseUtilService.addProgrammingSubmissionWithResultAndAssessor(programmingExercise,
                ParticipationFactory.generateProgrammingSubmission(true), TEST_PREFIX + "student3", TEST_PREFIX + "tutor1", AssessmentType.SEMI_AUTOMATIC, false).getLatestResult()
                .getId();
        request.put(url, new ProgrammingManualResultRequestDTO(resultOfOtherParticipation, 1.0, null, true, List.of(newFeedback), null), HttpStatus.BAD_REQUEST);

        assertThat(resultRepository.findByIdWithEagerFeedbacksElseThrow(concurrentResult.getId()).getFeedbacks()).extracting(Feedback::getId, Feedback::getType)
                .containsExactly(tuple(foreignFeedbackId, FeedbackType.AUTOMATIC));
        assertThat(resultRepository.findByIdWithEagerFeedbacksElseThrow(loadedResult.id()).getCompletionDate()).isNull();
        assertThat(resultRepository.findByIdWithEagerFeedbacksElseThrow(resultOfOtherParticipation).getFeedbacks())
                .noneMatch(feedback -> "detail".equals(feedback.getDetailText()));
    }

    /**
     * A rebuild of the submission adds an automatic result that is the latest one while its build is running and holds only the
     * feedback of the containers that have finished. The assessment a tutor opens meanwhile copies the last finished build.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void lockingWhileARebuildOfTheSubmissionIsRunningCopiesTheFeedbackOfTheLastFinishedBuild() throws Exception {
        var firstContainerTestCase = programmingExerciseUtilService.addTestCaseToProgrammingExercise(programmingExercise, "firstContainerTestCase");
        var secondContainerTestCase = programmingExerciseUtilService.addTestCaseToProgrammingExercise(programmingExercise, "secondContainerTestCase");
        var participation = setParticipationForProgrammingExercise(AssessmentType.SEMI_AUTOMATIC);
        var submission = programmingExerciseUtilService.createProgrammingSubmission(participation, true, gitService.getLastCommitHash(participation.getVcsRepositoryUri()));
        var finishedBuild = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, ZonedDateTime.now().minusHours(2), submission);
        participationUtilService.addTestCaseFeedbackToResult(finishedBuild, firstContainerTestCase, true, null);
        participationUtilService.addTestCaseFeedbackToResult(finishedBuild, secondContainerTestCase, false, "failed");
        // the rebuild's result: automatic and without a completion date until every container of the build has finished
        var runningRebuild = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, null, submission, false, false, 0D);
        participationUtilService.addTestCaseFeedbackToResult(runningRebuild, firstContainerTestCase, true, null);
        assertThat(runningRebuild.getId()).as("the running rebuild is the latest result").isGreaterThan(finishedBuild.getId());

        var lockedSubmission = request.get("/api/programming/programming-submissions/" + submission.getId() + "/lock", HttpStatus.OK,
                ProgrammingSubmissionForTutorAssessmentDTO.class);

        var lockedResult = latestResultOf(lockedSubmission);
        assertThat(lockedResult.feedbacks()).extracting(feedback -> feedback.testCase().id()).containsExactlyInAnyOrder(firstContainerTestCase.getId(),
                secondContainerTestCase.getId());
        assertThat(testCaseFeedbackRepository.findWithTestCaseByResultIds(List.of(lockedResult.id()))).hasSize(2);
        assertThat(resultRepository.findById(runningRebuild.getId())).as("the running rebuild is left as it is").isPresent()
                .hasValueSatisfying(result -> assertThat(result.getCompletionDate()).isNull());
    }

    private ProgrammingSubmission createSubmissionWithAutomaticPolicyFeedback() {
        var participation = setParticipationForProgrammingExercise(AssessmentType.SEMI_AUTOMATIC);
        var submission = programmingExerciseUtilService.createProgrammingSubmission(participation, true, gitService.getLastCommitHash(participation.getVcsRepositoryUri()));
        var automaticResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, ZonedDateTime.now().minusHours(2), submission);
        participationUtilService.addFeedbackToResult(policyFeedback(-1.0), automaticResult);
        return submission;
    }

    /**
     * Adds the manual result that an overlapping second lock request used to leave behind: an unfinished result of the next correction round with a copy of the automatic
     * policy feedback. The lock no longer creates it, so the test has to.
     */
    private Result addSecondManualResultWithPolicyFeedback(ProgrammingSubmission submission) {
        Result secondResult = participationUtilService.addResultToSubmission(AssessmentType.SEMI_AUTOMATIC, null, submission, TEST_PREFIX + "tutor1",
                List.of(policyFeedback(-1.0)));
        return resultRepository.findByIdWithEagerFeedbacksElseThrow(secondResult.getId());
    }

    private static Feedback policyFeedback(double credits) {
        return new Feedback().credits(credits).positive(false).type(FeedbackType.AUTOMATIC).text(Feedback.SUBMISSION_POLICY_FEEDBACK_IDENTIFIER + "Submission Penalty Policy")
                .detailText("You have submitted more often than the submission limit.");
    }

    private ProgrammingAssessmentResultDTO lockAndGetManualResult(long submissionId) throws Exception {
        var lockedSubmission = request.get("/api/programming/programming-submissions/" + submissionId + "/lock", HttpStatus.OK, ProgrammingSubmissionForTutorAssessmentDTO.class);
        var lockedResult = latestResultOf(lockedSubmission);
        assertThat(lockedResult.feedbacks()).extracting(ProgrammingAssessmentFeedbackDTO::type).containsExactly(FeedbackType.AUTOMATIC);
        return lockedResult;
    }

    private void submitEchoedAssessment(long participationId, ProgrammingAssessmentResultDTO loadedResult, HttpStatus expectedStatus) throws Exception {
        request.put("/api/programming/participations/" + participationId + "/manual-results?submit=true", echoWithNewFeedback(loadedResult, 1D), expectedStatus);
    }

    /**
     * Builds the request the way the editor does: with the loaded feedback unchanged and one new tutor feedback.
     */
    private static ProgrammingManualResultRequestDTO echoWithNewFeedback(ProgrammingAssessmentResultDTO loadedResult, double score) {
        var echo = ProgrammingRequests.manualResult(loadedResult);
        List<ProgrammingManualFeedbackDTO> feedbacks = new ArrayList<>(echo.feedbacks());
        feedbacks.addAll(ProgrammingRequests.manualFeedbacks(List.of(new Feedback().credits(2.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("well done"))));
        return new ProgrammingManualResultRequestDTO(echo.id(), score, null, true, feedbacks, echo.assessmentNote());
    }

    private static ProgrammingAssessmentResultDTO latestResultOf(ProgrammingSubmissionForTutorAssessmentDTO submission) {
        return submission.results().stream().max(Comparator.comparing(ProgrammingAssessmentResultDTO::id)).orElseThrow();
    }

    /**
     * Saving and then submitting an assessment that already owns a long feedback text must not lose it: the server
     * only re-attaches the stored row when the incoming feedback has an id AND {@code hasLongFeedbackText}, both of
     * which the request body has to carry.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void savingThenSubmittingKeepsExactlyOneUnchangedLongFeedbackRow() throws Exception {
        var manualLongFeedback = new Feedback().credits(0.0).type(FeedbackType.MANUAL_UNREFERENCED);
        var longText = "abc".repeat(5000);
        manualLongFeedback.setDetailText(longText);
        var result = new Result().feedbacks(List.of(manualLongFeedback)).score(0.0).rated(true);
        result.setExerciseId(programmingExercise.getId());
        // the endpoint writes the latest manual result of the participation, and only feedback of that result may be sent
        result.setSubmission(programmingExerciseStudentParticipation.getSubmissions().iterator().next());
        result.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        result.setAssessor(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        result = resultRepository.save(result);

        Long originalFeedbackId = result.getFeedbacks().iterator().next().getId();
        assertThat(longFeedbackTextRepository.findByFeedbackId(originalFeedbackId)).isPresent();

        String url = "/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results";
        var savedResult = request.putWithResponseBody(url, ProgrammingRequests.manualResult(result), ProgrammingAssessmentResultDTO.class, HttpStatus.OK);

        LinkedMultiValueMap<String, String> submitParams = new LinkedMultiValueMap<>();
        submitParams.add("submit", "true");
        var submittedResult = request.putWithResponseBodyAndParams(url, ProgrammingRequests.manualResult(savedResult), ProgrammingAssessmentResultDTO.class, HttpStatus.OK,
                submitParams);

        Long feedbackId = submittedResult.feedbacks().getFirst().id();
        assertThat(submittedResult.feedbacks()).allSatisfy(feedback -> assertThat(feedback.hasLongFeedbackText()).isTrue());
        var longFeedbackTexts = longFeedbackTextRepository.findByFeedbackIds(List.of(feedbackId));
        assertThat(longFeedbackTexts).hasSize(1);
        assertThat(longFeedbackTexts.getFirst().getText()).isEqualTo(longText);
        assertThat(longFeedbackTexts.getFirst().getFeedback().getId()).isEqualTo(feedbackId);
    }

    /**
     * The other half of the long-feedback contract: feedback the tutor has just typed. It has no id and no
     * {@code hasLongFeedbackText} — the client leaves the property out, which reads as {@code false} on the request
     * record. {@code Feedback#setDetailText} computed {@code true} for the oversized text and attached a long feedback
     * row, so writing that {@code false} back hid the row from {@code ResultService}, the cascade inserted it twice and
     * the unique index on {@code long_feedback_text.feedback_id} rejected the save with a 500.
     */
    @ParameterizedTest(name = "{displayName} [{index}] submit={0}")
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void creatingALongManualFeedbackStoresExactlyOneLongFeedbackRow(boolean submit) throws Exception {
        var longText = "abc".repeat(Constants.FEEDBACK_DETAIL_TEXT_SOFT_MAX_LENGTH);
        var newFeedback = new ProgrammingManualFeedbackDTO(null, null, longText, false, null, 0.0, null, FeedbackType.MANUAL_UNREFERENCED, null, null, null, null, null);
        var body = new ProgrammingManualResultRequestDTO(null, 0.0, null, true, List.of(newFeedback), null);

        String url = "/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results";
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("submit", String.valueOf(submit));
        var savedResult = request.putWithResponseBodyAndParams(url, body, ProgrammingAssessmentResultDTO.class, HttpStatus.OK, params);

        // the automatic feedback the lock copied into the manual result is kept next to the new tutor feedback
        assertThat(savedResult.feedbacks()).filteredOn(feedback -> feedback.type() == FeedbackType.MANUAL_UNREFERENCED).singleElement()
                .satisfies(feedback -> assertThat(feedback.hasLongFeedbackText()).isTrue());

        // fresh-session assert: the flag on the stored row and exactly one long feedback text holding the full text
        var storedResult = resultRepository.findByIdWithEagerSubmissionAndFeedbackAndAssessmentNoteElseThrow(savedResult.id());
        var storedTutorFeedback = storedResult.getFeedbacks().stream().filter(feedback -> feedback.getType() == FeedbackType.MANUAL_UNREFERENCED).toList();
        assertThat(storedTutorFeedback).hasSize(1);
        var storedFeedback = storedTutorFeedback.getFirst();
        assertThat(storedFeedback.getHasLongFeedbackText()).isTrue();
        assertThat(storedFeedback.getDetailText()).hasSizeLessThanOrEqualTo(Constants.FEEDBACK_PREVIEW_TEXT_MAX_LENGTH);
        var longFeedbackTexts = longFeedbackTextRepository.findByFeedbackIds(List.of(storedFeedback.getId()));
        assertThat(longFeedbackTexts).hasSize(1);
        assertThat(longFeedbackTexts.getFirst().getText()).isEqualTo(longText);
        assertThat(longFeedbackTexts.getFirst().getFeedback().getId()).isEqualTo(storedFeedback.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void submitsFeatureBonusSeparatelyFromExerciseCredits() throws Exception {
        programmingExercise.setBonusPoints(0.0);
        programmingExercise.setFeatureBonusPoints(5.0);
        programmingExerciseRepository.save(programmingExercise);

        String url = "/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results";
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("submit", "true");
        var feature = new ProgrammingManualFeedbackDTO(null, "Search", "Added full-text search.", false, null, 0.0, true, FeedbackType.MANUAL_UNREFERENCED, null, null, null, null,
                6.0);
        var regularFeedback = new ProgrammingManualFeedbackDTO(null, "Base work", "Core requirements met.", false, null, 7.0, true, FeedbackType.MANUAL_UNREFERENCED, null, null,
                null, null, null);
        var body = new ProgrammingManualResultRequestDTO(null, 70.0, null, true, List.of(feature, regularFeedback), null);
        var result = request.putWithResponseBodyAndParams(url, body, ProgrammingAssessmentResultDTO.class, HttpStatus.OK, params);
        assertThat(result.score()).isEqualTo(70.0);
        assertThat(result.feedbacks()).filteredOn(feedback -> feedback.featureBonusPoints() != null).singleElement().satisfies(feedback -> {
            assertThat(feedback.featureBonusPoints()).isEqualTo(6.0);
            assertThat(feedback.credits()).isZero();
        });
    }

    private static Stream<ProgrammingManualFeedbackDTO> invalidFeatureBonuses() {
        return Stream.of(
                // regular credits on a feature bonus
                new ProgrammingManualFeedbackDTO(null, "Search", "Added search.", false, null, 2.0, true, FeedbackType.MANUAL_UNREFERENCED, null, null, null, null, 6.0),
                // not an unreferenced feedback
                new ProgrammingManualFeedbackDTO(null, "Search", "Added search.", false, null, 0.0, true, FeedbackType.MANUAL, null, null, null, null, 6.0),
                new ProgrammingManualFeedbackDTO(null, "Search", "Added search.", false, "file:src/Main.java_line:1", 0.0, true, FeedbackType.MANUAL_UNREFERENCED, null, null, null,
                        null, 6.0),
                // amount outside (0, 9999]
                new ProgrammingManualFeedbackDTO(null, "Search", "Added search.", false, null, 0.0, true, FeedbackType.MANUAL_UNREFERENCED, null, null, null, null, 0.0),
                new ProgrammingManualFeedbackDTO(null, "Search", "Added search.", false, null, 0.0, true, FeedbackType.MANUAL_UNREFERENCED, null, null, null, null, 10000.0),
                // missing name or justification
                new ProgrammingManualFeedbackDTO(null, null, "Added search.", false, null, 0.0, true, FeedbackType.MANUAL_UNREFERENCED, null, null, null, null, 6.0),
                new ProgrammingManualFeedbackDTO(null, " ", "Added search.", false, null, 0.0, true, FeedbackType.MANUAL_UNREFERENCED, null, null, null, null, 6.0),
                new ProgrammingManualFeedbackDTO(null, "Search", null, false, null, 0.0, true, FeedbackType.MANUAL_UNREFERENCED, null, null, null, null, 6.0),
                new ProgrammingManualFeedbackDTO(null, "Search", " ", false, null, 0.0, true, FeedbackType.MANUAL_UNREFERENCED, null, null, null, null, 6.0));
    }

    @ParameterizedTest
    @MethodSource("invalidFeatureBonuses")
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void rejectsAnInvalidFeatureBonus(ProgrammingManualFeedbackDTO featureBonus) throws Exception {
        programmingExercise.setBonusPoints(0.0);
        programmingExercise.setFeatureBonusPoints(5.0);
        programmingExerciseRepository.save(programmingExercise);

        String url = "/api/programming/participations/" + programmingExerciseStudentParticipation.getId() + "/manual-results";
        var body = new ProgrammingManualResultRequestDTO(null, 0.0, null, true, List.of(featureBonus), null);
        request.put(url, body, HttpStatus.BAD_REQUEST);
    }

    private void assessmentDueDatePassed() {
        exerciseUtilService.updateAssessmentDueDate(programmingExercise.getId(), ZonedDateTime.now().minusSeconds(10));
    }

    private void overrideAssessment(HttpStatus httpStatus) throws Exception {
        var participation = programmingSubmission.getParticipation();
        var result = programmingSubmission.getLatestResult();
        assertThat(result).isNotNull();
        result.setScore(75D);
        List<Feedback> feedbacks = ParticipationFactory.generateFeedback().stream().peek(feedback -> feedback.setDetailText("Good work here"))
                .collect(Collectors.toCollection(ArrayList::new));
        result.setCompletionDate(ZonedDateTime.now());
        result.setFeedbacks(feedbacks);
        programmingSubmission.setParticipation(participation);
        result.setSubmission(programmingSubmission);
        // the editor posts the manual result it loaded for the participation in the URL, which is the one the lock created in initTestCase
        result.setId(studentParticipationRepository.findByIdWithResultsElseThrow(participation.getId()).getSubmissions().stream()
                .flatMap(submission -> submission.getResults().stream()).filter(Result::isManual).map(Result::getId).max(Comparator.naturalOrder()).orElseThrow());
        request.putWithResponseBody("/api/programming/participations/" + participation.getId() + "/manual-results", ProgrammingRequests.manualResult(result),
                ProgrammingAssessmentResultDTO.class, httpStatus);
    }

    private ProgrammingExerciseStudentParticipation setParticipationForProgrammingExercise(AssessmentType assessmentType) {
        programmingExercise.setDueDate(ZonedDateTime.now().minusDays(1));
        programmingExercise.setBuildAndTestStudentSubmissionsAfterDueDate(ZonedDateTime.now().minusDays(1));
        programmingExercise.setAssessmentType(assessmentType);
        programmingExercise = programmingExerciseRepository.save(programmingExercise);
        return participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student1");
    }

    private void cancelAssessment(HttpStatus expectedStatus) throws Exception {
        ProgrammingSubmission submission = ParticipationFactory.generateProgrammingSubmission(true);
        submission = programmingExerciseUtilService.addProgrammingSubmissionWithResultAndAssessor(programmingExercise, submission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1",
                AssessmentType.AUTOMATIC, true);
        request.put("/api/programming/programming-submissions/" + submission.getId() + "/cancel-assessment", null, expectedStatus);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void multipleCorrectionRoundsForExam() throws Exception {
        // Setup exam with 2 correction rounds and a programming exercise
        ExerciseGroup exerciseGroup1 = new ExerciseGroup();
        Exam exam = examUtilService.addExam(programmingExercise.getCourseViaExerciseGroupOrCourseMember());
        exam.setNumberOfCorrectionRoundsInExam(2);
        exam.addExerciseGroup(exerciseGroup1);
        exam.setVisibleDate(ZonedDateTime.now().minusHours(3));
        exam.setStartDate(ZonedDateTime.now().minusHours(2));
        exam.setEndDate(ZonedDateTime.now().minusHours(1));
        exam = examRepository.save(exam);

        Exam examWithExerciseGroups = examRepository.findWithExerciseGroupsAndExercisesById(exam.getId()).orElseThrow();
        exerciseGroup1 = examWithExerciseGroups.getExerciseGroups().getFirst();
        ProgrammingExercise exercise = ProgrammingExerciseFactory.generateProgrammingExerciseForExam(exerciseGroup1);
        exercise = programmingExerciseRepository.save(exercise);
        exerciseGroup1.addExercise(exercise);

        // add three user submissions with automatic results to student participation
        final var studentParticipation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + "student1");
        final var firstSubmission = programmingExerciseUtilService.createProgrammingSubmission(studentParticipation, true, "1");
        participationUtilService.addResultToSubmission(firstSubmission, AssessmentType.AUTOMATIC, null);
        final var secondSubmission = programmingExerciseUtilService.createProgrammingSubmission(studentParticipation, false, "2");
        participationUtilService.addResultToSubmission(secondSubmission, AssessmentType.AUTOMATIC, null);
        var latestCommitHash = gitService.getLastCommitHash(studentParticipation.getVcsRepositoryUri());
        // Ensure the existing submission matches the repository HEAD returned during locking
        final var thirdSubmission = programmingExerciseUtilService.createProgrammingSubmission(studentParticipation, false, latestCommitHash);
        var thirdSubmissionWithResult = participationUtilService.addResultToSubmission(thirdSubmission, AssessmentType.AUTOMATIC, null);
        // typed automatic feedback, so that the manual results of both rounds carry copies of it
        var testCase = programmingExerciseUtilService.addTestCaseToProgrammingExercise(exercise, "correctionRoundTest");
        participationUtilService.addTestCaseFeedbackToResult(thirdSubmissionWithResult.getLatestResult(), testCase, false, "correction round failure message");

        var submissionsOfParticipation = submissionRepository.findAllWithResultsAndAssessorByParticipationId(studentParticipation.getId());
        assertThat(submissionsOfParticipation).hasSize(3);
        for (final var submission : submissionsOfParticipation) {
            assertThat(submission.getResults()).isNotNull();
            assertThat(submission.getLatestResult()).isNotNull();
            assertThat(submission.getResults()).hasSize(1);
            assertThat(submission.getFirstResult().getAssessmentType()).isEqualTo(AssessmentType.AUTOMATIC);
        }

        // request to manually assess latest submission (correction round: 0)
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("lock", "true");
        params.add("correction-round", "0");
        queryInterceptor.startQueryCount();
        var submissionWithoutFirstAssessment = request.get("/api/programming/exercises/" + exercise.getId() + "/programming-submission-without-assessment", HttpStatus.OK,
                ProgrammingSubmissionForTutorAssessmentDTO.class, params);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from participation ") && sql.contains("correction_round") && sql.contains("count("))
                .hasSize(1).allSatisfy(sql -> assertThat(sql).doesNotContain("initialization_state", " join jhi_user "));
        // verify that a new submission was created
        // We want to get the third Submission, as it is the latest one, and contains an automatic result;
        assertThat(submissionWithoutFirstAssessment.id()).isNotEqualTo(firstSubmission.getId()).isNotEqualTo(secondSubmission.getId()).isEqualTo(thirdSubmission.getId());
        // verify that the lock has been set
        var manualResultLockedFirstRound = latestResultOf(submissionWithoutFirstAssessment);
        assertThat(manualResultLockedFirstRound.assessor().login()).isEqualTo(TEST_PREFIX + "tutor1");
        assertThat(manualResultLockedFirstRound.assessmentType()).isEqualTo(AssessmentType.SEMI_AUTOMATIC);

        // make sure that new result correctly appears inside the continue box
        LinkedMultiValueMap<String, String> paramsGetAssessedCR1Tutor1 = new LinkedMultiValueMap<>();
        paramsGetAssessedCR1Tutor1.add("assessedByTutor", "true");
        paramsGetAssessedCR1Tutor1.add("correction-round", "0");
        var assessedSubmissionList = request.getList("/api/programming/exercises/" + exercise.getId() + "/programming-submissions", HttpStatus.OK,
                ProgrammingSubmissionForAssessmentDTO.class, paramsGetAssessedCR1Tutor1);

        assertThat(assessedSubmissionList).hasSize(1);
        assertThat(assessedSubmissionList.getFirst().id()).isEqualTo(submissionWithoutFirstAssessment.id());
        assertThatRoundHasResult(assessedSubmissionList.getFirst(), 0, manualResultLockedFirstRound.id());

        // assess submission and submit
        List<Feedback> feedbacks = ParticipationFactory.generateFeedback().stream().peek(feedback -> feedback.setDetailText("Good work here"))
                .collect(Collectors.toCollection(ArrayList::new));
        var firstAssessment = new ProgrammingManualResultRequestDTO(manualResultLockedFirstRound.id(), 80D, null, true, ProgrammingRequests.manualFeedbacks(feedbacks), null);

        params = new LinkedMultiValueMap<>();
        params.add("submit", "true");
        params.add("correction-round", "0");

        ProgrammingAssessmentResultDTO firstSubmittedManualResult = request.putWithResponseBodyAndParams(
                "/api/programming/participations/" + studentParticipation.getId() + "/manual-results", firstAssessment, ProgrammingAssessmentResultDTO.class, HttpStatus.OK,
                params);

        // make sure that new result correctly appears after the assessment for first correction round
        assessedSubmissionList = request.getList("/api/programming/exercises/" + exercise.getId() + "/programming-submissions", HttpStatus.OK,
                ProgrammingSubmissionForAssessmentDTO.class, paramsGetAssessedCR1Tutor1);

        assertThat(assessedSubmissionList).hasSize(1);
        assertThat(assessedSubmissionList.getFirst().id()).isEqualTo(submissionWithoutFirstAssessment.id());
        assertThatRoundHasResult(assessedSubmissionList.getFirst(), 0, firstSubmittedManualResult.id());

        // change the user here, so that for the next query the result will show up again.
        // set to true, if a tutor is only able to assess a submission if they have not assessed it any prior correction rounds
        var storedFirstManualResult = resultRepository.findByIdElseThrow(firstSubmittedManualResult.id());
        storedFirstManualResult.setAssessor(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"));
        resultRepository.save(storedFirstManualResult);
        assertThat(storedFirstManualResult.getAssessor().getLogin()).isEqualTo(TEST_PREFIX + "instructor1");

        // verify that the result is stored against the expected submission and participation
        assertThat(firstSubmittedManualResult).isNotNull();
        assertThat(storedFirstManualResult.getSubmission().getId()).isEqualTo(submissionWithoutFirstAssessment.id());
        assertThat(storedFirstManualResult.getSubmission().getParticipation().getId()).isEqualTo(studentParticipation.getId());

        // verify that the relationship between student participation,
        var databaseRelationshipStateOfResultsOverParticipation = studentParticipationRepository.findWithEagerSubmissionsAndResultsAssessorsById(studentParticipation.getId());
        assertThat(databaseRelationshipStateOfResultsOverParticipation).isPresent();
        var fetchedParticipation = databaseRelationshipStateOfResultsOverParticipation.get();

        assertThat(fetchedParticipation.getSubmissions()).hasSize(3);
        assertThat(fetchedParticipation.findLatestSubmission().map(Submission::getId)).contains(submissionWithoutFirstAssessment.id());
        assertThat(fetchedParticipation.findLatestResult().getId()).isEqualTo(firstSubmittedManualResult.id());

        var databaseRelationshipStateOfResultsOverSubmission = studentParticipationRepository
                .findAllWithEagerSubmissionsAndEagerResultsAndEagerAssessorByExerciseId(exercise.getId());
        assertThat(databaseRelationshipStateOfResultsOverSubmission).hasSize(1);
        fetchedParticipation = databaseRelationshipStateOfResultsOverSubmission.getFirst();
        assertThat(fetchedParticipation.getSubmissions()).hasSize(3);
        assertThat(fetchedParticipation.findLatestSubmission()).isPresent();
        // it should contain the latest automatic result, and the lock for the manual result
        assertThat(fetchedParticipation.findLatestSubmission().orElseThrow().getResults()).hasSize(2);
        assertThat(fetchedParticipation.findLatestSubmission().orElseThrow().getLatestResult().getId()).isEqualTo(firstSubmittedManualResult.id());

        // The assessment dashboard asks for the same submission WITHOUT locking it, to find out whether it offers a
        // second correction round at all. That variant loads the first round's result without its feedback, so
        // nothing may try to read or add feedback of it - doing so answered 500 and the dashboard never offered the round.
        LinkedMultiValueMap<String, String> paramsSecondCorrectionWithoutLock = new LinkedMultiValueMap<>();
        paramsSecondCorrectionWithoutLock.add("correction-round", "1");
        final var unlockedSubmissionForSecondRound = request.get("/api/programming/exercises/" + exercise.getId() + "/programming-submission-without-assessment", HttpStatus.OK,
                ProgrammingSubmissionForTutorAssessmentDTO.class, paramsSecondCorrectionWithoutLock);
        assertThat(unlockedSubmissionForSecondRound.id()).isEqualTo(submissionWithoutFirstAssessment.id());

        // An older submission link for round two must reopen the current commit with the feedback of round one.
        queryInterceptor.startQueryCount();
        var roundTwoFromOlderLink = request.get("/api/programming/programming-submissions/" + firstSubmission.getId() + "/lock?correction-round=1", HttpStatus.OK,
                ProgrammingSubmissionForTutorAssessmentDTO.class);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from long_feedback_text "));
        assertThat(roundTwoFromOlderLink.id()).isEqualTo(thirdSubmission.getId());
        var secondRoundDraft = latestResultOf(roundTwoFromOlderLink);
        assertThat(secondRoundDraft.feedbacks()).extracting(ProgrammingAssessmentFeedbackDTO::detailText).contains("Good work here", "correction round failure message");
        request.put("/api/programming/programming-submissions/" + thirdSubmission.getId() + "/cancel-assessment?resultId=" + secondRoundDraft.id(), null, HttpStatus.OK);

        // SECOND ROUND OF CORRECTION
        LinkedMultiValueMap<String, String> paramsSecondCorrection = new LinkedMultiValueMap<>();
        paramsSecondCorrection.add("lock", "true");
        paramsSecondCorrection.add("correction-round", "1");

        final var submissionWithoutSecondAssessment = request.get("/api/programming/exercises/" + exercise.getId() + "/programming-submission-without-assessment", HttpStatus.OK,
                ProgrammingSubmissionForTutorAssessmentDTO.class, paramsSecondCorrection);

        // verify that the submission is not new
        // it should contain the latest automatic result, and the first manual result, and the lock for the second manual result
        assertThat(submissionWithoutSecondAssessment.id()).isNotEqualTo(firstSubmission.getId()).isNotEqualTo(secondSubmission.getId()).isEqualTo(thirdSubmission.getId())
                .isEqualTo(submissionWithoutFirstAssessment.id());
        // verify that the lock has been set
        final var manualResultLockedSecondRound = latestResultOf(submissionWithoutSecondAssessment);
        assertThat(manualResultLockedSecondRound.assessor().login()).isEqualTo(TEST_PREFIX + "tutor1");
        assertThat(manualResultLockedSecondRound.assessmentType()).isEqualTo(AssessmentType.SEMI_AUTOMATIC);

        // verify that the relationship between student participation,
        databaseRelationshipStateOfResultsOverParticipation = studentParticipationRepository.findWithEagerSubmissionsAndResultsAssessorsById(studentParticipation.getId());
        assertThat(databaseRelationshipStateOfResultsOverParticipation).isPresent();
        fetchedParticipation = databaseRelationshipStateOfResultsOverParticipation.get();

        assertThat(fetchedParticipation.getSubmissions()).hasSize(3);
        assertThat(fetchedParticipation.findLatestSubmission().map(Submission::getId)).contains(submissionWithoutSecondAssessment.id());
        assertThat(participationUtilService.getResultsForParticipation(fetchedParticipation).stream().filter(result -> result.getCompletionDate() == null).findFirst()
                .map(Result::getId)).contains(manualResultLockedSecondRound.id());

        databaseRelationshipStateOfResultsOverSubmission = studentParticipationRepository.findAllWithEagerSubmissionsAndEagerResultsAndEagerAssessorByExerciseId(exercise.getId());
        assertThat(databaseRelationshipStateOfResultsOverSubmission).hasSize(1);
        fetchedParticipation = databaseRelationshipStateOfResultsOverSubmission.getFirst();
        assertThat(fetchedParticipation.getSubmissions()).hasSize(3);
        assertThat(fetchedParticipation.findLatestSubmission()).isPresent();
        assertThat(fetchedParticipation.findLatestSubmission().orElseThrow().getResults()).hasSize(3);
        assertThat(fetchedParticipation.findLatestSubmission().orElseThrow().getLatestResult().getId()).isEqualTo(manualResultLockedSecondRound.id());

        // assess submission and submit
        assertThat(manualResultLockedFirstRound.id()).isNotEqualTo(manualResultLockedSecondRound.id());
        var secondAssessment = new ProgrammingManualResultRequestDTO(manualResultLockedSecondRound.id(), 90D, null, true, ProgrammingRequests.manualFeedbacks(feedbacks), null);

        paramsSecondCorrection.add("lock", "true");

        var secondSubmittedManualResult = request.putWithResponseBodyAndParams("/api/programming/participations/" + studentParticipation.getId() + "/manual-results",
                secondAssessment, ProgrammingAssessmentResultDTO.class, HttpStatus.OK, paramsSecondCorrection);
        assertThat(secondSubmittedManualResult).isNotNull();

        // make sure that new result correctly appears after the assessment for second correction round
        LinkedMultiValueMap<String, String> paramsGetAssessedCR2 = new LinkedMultiValueMap<>();
        paramsGetAssessedCR2.add("assessedByTutor", "true");
        paramsGetAssessedCR2.add("correction-round", "1");
        assessedSubmissionList = request.getList("/api/programming/exercises/" + exercise.getId() + "/programming-submissions", HttpStatus.OK,
                ProgrammingSubmissionForAssessmentDTO.class, paramsGetAssessedCR2);

        assertThat(assessedSubmissionList).hasSize(1);
        assertThat(assessedSubmissionList.getFirst().id()).isEqualTo(submissionWithoutSecondAssessment.id());
        // The dashboard finds the result of a correction round via the round stored on the result itself, so it has
        // to survive the wire.
        assertThatRoundHasResult(assessedSubmissionList.getFirst(), 1, manualResultLockedSecondRound.id());

        // make sure that they do not appear for the first correction round as the tutor only assessed the second correction round
        LinkedMultiValueMap<String, String> paramsGetAssessedCR1 = new LinkedMultiValueMap<>();
        paramsGetAssessedCR1.add("assessedByTutor", "true");
        paramsGetAssessedCR1.add("correction-round", "0");
        assessedSubmissionList = request.getList("/api/programming/exercises/" + exercise.getId() + "/programming-submissions", HttpStatus.OK,
                ProgrammingSubmissionForAssessmentDTO.class, paramsGetAssessedCR1);

        assertThat(assessedSubmissionList).isEmpty();

        // Student should not have received a result over WebSocket as manual correction is ongoing
        verify(websocketMessagingService, never()).sendMessageToUser(notNull(), userTopic("/topic/newResults"), isA(ResultResponseDTO.class));
    }

    private static void assertThatRoundHasResult(ProgrammingSubmissionForAssessmentDTO submission, int correctionRound, Long resultId) {
        assertThat(submission.results()).filteredOn(ProgrammingAssessmentResultDTO::correctionRound, correctionRound).extracting(ProgrammingAssessmentResultDTO::id)
                .containsExactly(resultId);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void overrideProgrammingAssessmentAfterComplaint() throws Exception {
        User student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElse(null);

        // Starting participation
        StudentParticipation participation = ParticipationFactory.generateProgrammingExerciseStudentParticipation(InitializationState.INITIALIZED, programmingExercise, student1);
        studentParticipationRepository.save(participation);

        // Creating submission
        ProgrammingSubmission programmingSubmission = ParticipationFactory.generateProgrammingSubmission(true);
        programmingSubmission.setType(SubmissionType.MANUAL);
        programmingSubmission.setParticipation(participation);
        programmingSubmission.setSubmitted(Boolean.TRUE);
        programmingSubmission.setSubmissionDate(ZonedDateTime.now());
        programmingSubmission = submissionRepository.save(programmingSubmission);

        // assess this submission
        User tutor1 = userTestRepository.findOneByLogin(TEST_PREFIX + "tutor1").orElse(null);
        Result initialResult = ParticipationFactory.generateResult(true, 50);
        initialResult.setAssessor(tutor1);
        initialResult.setHasComplaint(true);
        initialResult.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        initialResult.setExerciseId(programmingExercise.getId());
        initialResult.setSubmission(programmingSubmission);
        initialResult = resultRepository.save(initialResult);

        programmingSubmission.addResult(initialResult);
        programmingSubmission = submissionRepository.save(programmingSubmission);

        // complaining
        Complaint complaint = new Complaint().result(initialResult).complaintText("This is not fair");
        complaint = complaintRepo.save(complaint);

        // Creating complaint response
        ComplaintResponse complaintResponse = complaintUtilService.createInitialEmptyResponse(TEST_PREFIX + "tutor2", complaint);
        complaintResponse.getComplaint().setAccepted(true);
        complaintResponse.setResponseText("accepted");
        List<Feedback> complaintFeedback = new ArrayList<>();
        addAssessmentFeedbackAndCheckScore(complaintFeedback, 40.0, 40D);
        addAssessmentFeedbackAndCheckScore(complaintFeedback, 30.0, 70D);
        addAssessmentFeedbackAndCheckScore(complaintFeedback, 30.0, 100D);
        final var assessmentUpdate = assessmentUpdateDTO(complaintFeedback, complaintResponse);

        // update assessment after Complaint, now 100%
        ProgrammingAssessmentResultDTO resultAfterComplaint = request.putWithResponseBody(
                "/api/programming/programming-submissions/" + programmingSubmission.getId() + "/assessment-after-complaint", assessmentUpdate, ProgrammingAssessmentResultDTO.class,
                HttpStatus.OK);
        Double resultAfterComplaintScore = resultAfterComplaint.score();

        // Now, override the complaint response with another assessment -> now 10%
        List<Feedback> overrideFeedback = new ArrayList<>();
        addAssessmentFeedbackAndCheckScore(overrideFeedback, 10.0, 10D);
        assertThat(resultAfterComplaint).isNotNull();
        var override = new ProgrammingManualResultRequestDTO(resultAfterComplaint.id(), 10D, null, true, ProgrammingRequests.manualFeedbacks(overrideFeedback), null);

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("submit", "true");
        ProgrammingAssessmentResultDTO overwrittenResult = request.putWithResponseBodyAndParams(
                "/api/programming/participations/" + programmingSubmission.getParticipation().getId() + "/manual-results", override, ProgrammingAssessmentResultDTO.class,
                HttpStatus.OK, params);
        initialResult = resultRepository.findById(initialResult.getId()).orElseThrow();

        assertThat(overwrittenResult.id()).isEqualTo(resultAfterComplaint.id());
        assertThat(initialResult.getScore()).isEqualTo(50D); // first result has a score of 50%
        assertThat(resultAfterComplaintScore).isEqualTo(100D); // score after complaint evaluation got changed to 100% (which is in a new result now)
        assertThat(overwrittenResult.score()).isEqualTo(10D); // the instructor overwrote the score to 10%
        assertThat(overwrittenResult.hasComplaint()).isFalse(); // The result has no complaint, as it is the answer for one
        assertThat(initialResult.hasComplaint()).isTrue(); // Very important: It must not be overwritten whether the result actually had a complaint

        // Also check that it's correctly saved in the database
        ProgrammingSubmission savedSubmission = programmingSubmissionRepository.findWithEagerResultsById(programmingSubmission.getId()).orElse(null);
        assertThat(savedSubmission).isNotNull();
        assertThat(savedSubmission.getLatestResult().getScore()).isEqualTo(10D);
        assertThat(savedSubmission.getFirstManualResult().hasComplaint()).isTrue();
        assertThat(savedSubmission.getLatestResult().hasComplaint()).isFalse();

    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testDeleteResult() throws Exception {
        Course course = exerciseUtilService.addCourseWithOneExerciseAndSubmissions(TEST_PREFIX, "modeling", 1,
                Optional.of(TestResourceUtils.loadFileFromResources("test-data/model-submission/model.54727.json")));
        Exercise exercise = exerciseRepository.findAllExercisesByCourseId(course.getId()).stream().findFirst().orElseThrow();

        exerciseUtilService.addAutomaticAssessmentToExercise(exercise);
        exerciseUtilService.addAutomaticAssessmentToExercise(exercise);
        exerciseUtilService.addAutomaticAssessmentToExercise(exercise);
        exerciseUtilService.addAssessmentToExercise(exercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        exerciseUtilService.addAssessmentToExercise(exercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor2"));

        var submissions = participationUtilService.getAllSubmissionsOfExercise(exercise);
        Submission submission = submissions.getFirst();
        assertThat(submission.getResults()).hasSize(5);
        Result firstResult = submission.getFirstResult();
        Result midResult = resultsInCreationOrder(submission).get(2);
        Result firstSemiAutomaticResult = resultsInCreationOrder(submission).get(3);

        Result lastResult = submission.getLatestResult();
        // we will only delete the middle automatic result at index 2
        request.delete(
                "/api/programming/participations/" + submission.getParticipation().getId() + "/programming-submissions/" + submission.getId() + "/results/" + midResult.getId(),
                HttpStatus.OK);
        submission = submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(submission.getId());
        assertThat(submission.getResults()).hasSize(4);
        assertThat(submission.getFirstResult()).isEqualTo(firstResult);
        assertThat(resultsInCreationOrder(submission).get(2)).isEqualTo(firstSemiAutomaticResult);
        assertThat(resultsInCreationOrder(submission).get(3)).isEqualTo(submission.getLatestResult()).isEqualTo(lastResult);
    }

    @ParameterizedTest
    @EnumSource(value = AssessmentType.class, names = { "AUTOMATIC", "SEMI_AUTOMATIC" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteProgrammingResultWithDependentFeedbackAndNote(AssessmentType assessmentType) throws Exception {
        var submission = programmingExerciseUtilService.addProgrammingSubmissionWithResultAndAssessor(programmingExercise, ParticipationFactory.generateProgrammingSubmission(true),
                TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", assessmentType, true);
        var result = resultRepository.findByIdWithEagerSubmissionAndFeedbackAndAssessmentNoteElseThrow(submission.getLatestResult().getId());
        var longFeedback = new Feedback().credits(1.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("long feedback ".repeat(1000));
        result.setFeedbacks(List.of(longFeedback));
        var note = new AssessmentNote();
        note.setNote("Internal assessment note");
        result.setAssessmentNote(note);
        result = resultRepository.saveAndFlush(result);
        long resultId = result.getId();
        long feedbackId = result.getFeedbacks().iterator().next().getId();
        long noteId = result.getAssessmentNote().getId();
        assertThat(longFeedbackTextRepository.findByFeedbackId(feedbackId)).isPresent();
        var testCase = programmingExerciseUtilService.addTestCaseToProgrammingExercise(programmingExercise, "deletedResultTest");
        var typedFeedback = participationUtilService.addTestCaseFeedbackToResult(result, testCase, false, "failed test");
        var scaFeedback = participationUtilService.addScaFeedbackToResult(result, StaticCodeAnalysisTool.CHECKSTYLE, "Code Style", "Whitespace", "missing whitespace");
        var retainedResult = new Result().submission(submission).assessmentType(AssessmentType.AUTOMATIC).score(25D);
        retainedResult.setExerciseId(programmingExercise.getId());
        retainedResult = resultRepository.saveAndFlush(retainedResult);
        var retainedFeedback = participationUtilService.addTestCaseFeedbackToResult(retainedResult, testCase, true, null);

        request.delete("/api/programming/participations/" + submission.getParticipation().getId() + "/programming-submissions/" + submission.getId() + "/results/" + resultId,
                HttpStatus.OK);

        assertThat(resultRepository.findById(resultId)).isEmpty();
        assertThat(feedbackRepository.findById(feedbackId)).isEmpty();
        assertThat(longFeedbackTextRepository.findByFeedbackId(feedbackId)).isEmpty();
        assertThat(assessmentNoteRepository.findById(noteId)).isEmpty();
        assertThat(testCaseFeedbackRepository.findById(typedFeedback.getId())).isEmpty();
        assertThat(scaFeedbackRepository.findById(scaFeedback.getId())).isEmpty();
        var storedSubmission = submissionRepository.findByIdWithResultsElseThrow(submission.getId());
        assertThat(storedSubmission.getResults()).extracting(Result::getId).containsExactly(retainedResult.getId());
        assertThat(resultRepository.findById(retainedResult.getId())).get().extracting(Result::getScore).isEqualTo(25D);
        assertThat(testCaseFeedbackRepository.findById(retainedFeedback.getId())).isPresent();
    }

    @ParameterizedTest
    @EnumSource(value = CourseRole.class, names = { "STUDENT", "TEACHING_ASSISTANT", "EDITOR" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void deleteAssessmentChecksInstructorRoleBeforeLookingUpResult(CourseRole role) throws Exception {
        Course course = programmingExercise.getCourseViaExerciseGroupOrCourseMember();
        User caller = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        userUtilService.unenrollUserFromCourse(caller, course);
        userUtilService.enrollUserInCourse(caller, course, role);
        Submission before = submissionRepository.findByIdWithResultsElseThrow(programmingSubmission.getId());
        List<Long> resultIds = before.getResults().stream().map(Result::getId).toList();
        request.delete("/api/programming/participations/" + before.getParticipation().getId() + "/programming-submissions/" + before.getId() + "/results/" + Long.MAX_VALUE,
                HttpStatus.FORBIDDEN);
        Submission stored = submissionRepository.findByIdWithResultsElseThrow(before.getId());
        assertThat(stored.getParticipation().getId()).isEqualTo(before.getParticipation().getId());
        assertThat(stored.getResults()).extracting(Result::getId).containsExactlyInAnyOrderElementsOf(resultIds);
        assertThat(((ProgrammingSubmission) stored).getCommitHash()).isEqualTo(programmingSubmission.getCommitHash());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void deleteAssessmentOfOtherTutorAsTutor() throws Exception {
        deleteAssessmentAsForbiddenUser();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void deleteAssessmentAsTutor() throws Exception {
        deleteAssessmentAsForbiddenUser();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void deleteOwnAssessmentAsStudent() throws Exception {
        deleteAssessmentAsForbiddenUser();
    }

    private void deleteAssessmentAsForbiddenUser() throws Exception {
        ProgrammingSubmission submission = ParticipationFactory.generateProgrammingSubmission(true);
        submission = programmingExerciseUtilService.addProgrammingSubmissionWithResultAndAssessor(programmingExercise, submission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1",
                AssessmentType.AUTOMATIC, true);
        assertThat(submission.getResults()).hasSize(1);

        request.delete("/api/programming/participations/" + submission.getParticipation().getId() + "/programming-submissions/" + submission.getId() + "/results/"
                + submission.getFirstResult().getId(), HttpStatus.FORBIDDEN);

        assertThat(submission.getResults()).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteAssessmentAsInstructor() throws Exception {
        Course course = exerciseUtilService.addCourseWithOneExerciseAndSubmissions(TEST_PREFIX, "programming", 1, Optional.empty());
        Exercise exercise = exerciseRepository.findAllExercisesByCourseId(course.getId()).stream().findFirst().orElseThrow();

        exerciseUtilService.addAutomaticAssessmentToExercise(exercise);
        exerciseUtilService.addAutomaticAssessmentToExercise(exercise);
        exerciseUtilService.addAssessmentToExercise(exercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));

        var submissions = participationUtilService.getAllSubmissionsOfExercise(exercise);
        Submission submission = submissions.getFirst();
        request.delete("/api/programming/participations/" + submission.getParticipation().getId() + "/programming-submissions/" + submission.getId() + "/results/" + Long.MAX_VALUE,
                HttpStatus.NOT_FOUND);
        request.delete("/api/programming/participations/" + submission.getParticipation().getId() + "/programming-submissions/" + Long.MAX_VALUE + "/results/"
                + submission.getFirstResult().getId(), HttpStatus.NOT_FOUND);
        Result resultToDelete = resultsInCreationOrder(submission).get(0);
        Result secondResult = resultsInCreationOrder(submission).get(1);
        Result thirdResult = resultsInCreationOrder(submission).get(2);
        assertThat(submission.getResults()).hasSize(3);

        request.delete("/api/programming/participations/" + submission.getParticipation().getId() + "/programming-submissions/" + submission.getId() + "/results/"
                + resultToDelete.getId(), HttpStatus.OK);

        submission = submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(submission.getId());
        assertThat(submission.getResults()).hasSize(2);
        assertThat(resultsInCreationOrder(submission).get(0)).isEqualTo(secondResult);
        assertThat(resultsInCreationOrder(submission).get(1)).isEqualTo(thirdResult);
    }

    /**
     * The results of a submission in the order they were created. The submission's results are an unordered set, so a
     * test that cares about the order of creation has to say so; ids ascend with creation.
     */
    private static List<Result> resultsInCreationOrder(Submission submission) {
        return submission.getResults().stream().filter(Objects::nonNull).sorted(Comparator.comparing(Result::getId)).toList();
    }

    /**
     * Builds the after-complaint request body the way the tutor editor does: the feedback list plus the loaded complaint
     * response carrying the accept/reject decision.
     */
    private static ProgrammingAssessmentUpdateDTO assessmentUpdateDTO(List<Feedback> feedbacks, ComplaintResponse complaintResponse) {
        return assessmentUpdateOf(ProgrammingRequests.manualFeedbacks(feedbacks), complaintResponse);
    }

    private static ProgrammingAssessmentUpdateDTO assessmentUpdateOf(List<ProgrammingManualFeedbackDTO> feedbacks, ComplaintResponse complaintResponse) {
        var complaint = complaintResponse.getComplaint();
        var complaintResponseDTO = new ProgrammingAssessmentUpdateDTO.ComplaintResponseDTO(complaintResponse.getId(), complaintResponse.getResponseText(),
                new ProgrammingAssessmentUpdateDTO.ComplaintDTO(complaint.getId(), complaint.isAccepted()));
        return new ProgrammingAssessmentUpdateDTO(feedbacks, complaintResponseDTO, null);
    }
}
