package de.tum.cit.aet.artemis.fileupload;

import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.userTopic;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.isA;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.notNull;
import static org.mockito.Mockito.verify;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.assertj.core.data.Offset;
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

import de.tum.cit.aet.artemis.assessment.domain.AssessmentNote;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Complaint;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintResponse;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.GradingInstructionDTO;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseAssessmentDashboardDTO;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.team.TeamUtilService;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.fileupload.dto.FileUploadAssessmentInputDTO;
import de.tum.cit.aet.artemis.fileupload.dto.FileUploadAssessmentUpdateDTO;
import de.tum.cit.aet.artemis.fileupload.dto.FileUploadComplaintResponseInputDTO;
import de.tum.cit.aet.artemis.fileupload.dto.FileUploadExerciseDTO;
import de.tum.cit.aet.artemis.fileupload.dto.FileUploadFeedbackDTO;
import de.tum.cit.aet.artemis.fileupload.dto.FileUploadFeedbackInputDTO;
import de.tum.cit.aet.artemis.fileupload.dto.FileUploadResultDTO;
import de.tum.cit.aet.artemis.fileupload.dto.FileUploadSubmissionDTO;
import de.tum.cit.aet.artemis.fileupload.dto.UpdateFileUploadExerciseDTO;
import de.tum.cit.aet.artemis.fileupload.util.FileUploadExerciseFactory;
import de.tum.cit.aet.artemis.programming.dto.ResultResponseDTO;

class FileUploadAssessmentIntegrationTest extends AbstractFileUploadIntegrationTest {

    private static final String TEST_PREFIX = "fileuploadassessment";

    public static final String API_FILE_UPLOAD_SUBMISSIONS = "/api/fileupload/file-upload-submissions/";

    private FileUploadExercise afterReleaseFileUploadExercise;

    private Course course;

    @Autowired
    private TeamUtilService teamUtilService;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 2, 2, 0, 1);
        course = fileUploadExerciseUtilService.addEnrolledCourseWithThreeFileUploadExercise(TEST_PREFIX);
        afterReleaseFileUploadExercise = ExerciseUtilService.findFileUploadExerciseWithTitle(course.getExercises(), "released");
    }

    private List<Feedback> exerciseWithSGI() throws Exception {
        exerciseUtilService.addGradingInstructionsToExercise(afterReleaseFileUploadExercise);
        FileUploadExerciseDTO receivedFileUploadExercise = request.putWithResponseBody("/api/fileupload/file-upload-exercises/" + afterReleaseFileUploadExercise.getId(),
                UpdateFileUploadExerciseDTO.of(afterReleaseFileUploadExercise), FileUploadExerciseDTO.class, HttpStatus.OK);
        assertThat(receivedFileUploadExercise.id()).isEqualTo(afterReleaseFileUploadExercise.getId());
        afterReleaseFileUploadExercise
                .setGradingCriteria(receivedFileUploadExercise.gradingCriteria().stream().map(gradingCriterionDTO -> gradingCriterionDTO.toEntity()).collect(Collectors.toSet()));
        return ParticipationFactory.applySGIonFeedback(afterReleaseFileUploadExercise);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void saveAssessmentRejectsForeignGradingInstruction(boolean submit) throws Exception {
        var submission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessor(afterReleaseFileUploadExercise,
                ParticipationFactory.generateFileUploadSubmission(true), TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        var originalResult = resultRepository.findByIdWithEagerFeedbacksElseThrow(submission.getLatestResult().getId());
        var originalFeedbackIds = originalResult.getFeedbacks().stream().map(Feedback::getId).toList();
        var params = new LinkedMultiValueMap<String, String>();
        params.add("submit", Boolean.toString(submit));

        request.putWithResponseBodyAndParams(API_FILE_UPLOAD_SUBMISSIONS + submission.getId() + "/feedback", assessmentInput(feedbackWithForeignInstruction(), "changed note"),
                FileUploadResultDTO.class, HttpStatus.BAD_REQUEST, params);

        var unchangedResult = resultRepository.findByIdWithEagerFeedbacksElseThrow(originalResult.getId());
        assertThat(unchangedResult.getFeedbacks()).extracting(Feedback::getId).containsExactlyInAnyOrderElementsOf(originalFeedbackIds);
        assertThat(unchangedResult.getScore()).isEqualTo(originalResult.getScore());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void saveFirstAssessmentRejectsForeignFeedbackWithoutCreatingResult() throws Exception {
        // a submission that has not been assessed yet, so the save would create a new result
        var submission = fileUploadExerciseUtilService.addFileUploadSubmission(afterReleaseFileUploadExercise, ParticipationFactory.generateFileUploadSubmission(true),
                TEST_PREFIX + "student1");
        // a feedback stored on the result of another submission
        var otherSubmission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessor(afterReleaseFileUploadExercise,
                ParticipationFactory.generateFileUploadSubmission(true), TEST_PREFIX + "student2", TEST_PREFIX + "tutor1");
        var otherFeedback = new Feedback().credits(1.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("detail of the other result");
        participationUtilService.addFeedbackToResult(otherFeedback, otherSubmission.getLatestResult());

        var foreignFeedback = new Feedback().credits(1.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("changed");
        foreignFeedback.setId(otherFeedback.getId());
        request.putWithResponseBodyAndParams(API_FILE_UPLOAD_SUBMISSIONS + submission.getId() + "/feedback", assessmentInput(List.of(foreignFeedback), "note"),
                FileUploadResultDTO.class, HttpStatus.BAD_REQUEST, new LinkedMultiValueMap<>());

        assertThat(submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(submission.getId()).getResults())
                .as("the refused first assessment leaves no result on the submission").isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void complaintUpdateRejectsForeignGradingInstructionBeforeResolvingComplaint() throws Exception {
        var submission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessor(afterReleaseFileUploadExercise,
                ParticipationFactory.generateFileUploadSubmission(true), TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        var complaint = complaintRepository.save(new Complaint().result(submission.getLatestResult()).complaintText("Please review"));
        var response = complaintUtilService.createInitialEmptyResponse(TEST_PREFIX + "tutor2", complaint);
        var update = new FileUploadAssessmentUpdateDTO(feedbackInputDTOs(feedbackWithForeignInstruction()),
                new FileUploadComplaintResponseInputDTO(response.getId(), "Accepted", true), null);

        request.putWithResponseBody(API_FILE_UPLOAD_SUBMISSIONS + submission.getId() + "/assessment-after-complaint", update, FileUploadResultDTO.class, HttpStatus.BAD_REQUEST);

        var unchangedComplaint = complaintRepository.findWithEagerComplaintResponseByResultSubmissionId(submission.getId()).orElseThrow();
        assertThat(unchangedComplaint.isAccepted()).isNull();
        assertThat(unchangedComplaint.getComplaintResponse().getSubmittedTime()).isNull();
        assertThat(submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(submission.getId()).getResults()).hasSize(1);
    }

    private List<Feedback> feedbackWithForeignInstruction() {
        var otherExercise = ExerciseUtilService.findFileUploadExerciseWithTitle(course.getExercises(), "assessed");
        var criteria = gradingCriterionRepository.saveAll(exerciseUtilService.addGradingInstructionsToExercise(otherExercise));
        var feedback = new Feedback().credits(1.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("foreign grading instruction");
        feedback.setGradingInstruction(criteria.getFirst().getStructuredGradingInstructions().iterator().next());
        return List.of(feedback);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSubmitFileUploadAssessment_asInstructor() throws Exception {
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        fileUploadSubmission = fileUploadExerciseUtilService.addFileUploadSubmission(afterReleaseFileUploadExercise, fileUploadSubmission, TEST_PREFIX + "student1");

        var params = new LinkedMultiValueMap<String, String>();
        params.add("submit", "true");
        List<Feedback> feedbacks = exerciseWithSGI();
        FileUploadAssessmentInputDTO body = assessmentInput(feedbacks, "text");

        FileUploadResultDTO result = request.putWithResponseBodyAndParams(API_FILE_UPLOAD_SUBMISSIONS + fileUploadSubmission.getId() + "/feedback", body, FileUploadResultDTO.class,
                HttpStatus.OK, params);

        assertThat(result).as("submitted result found").isNotNull();
        assertThat(result.rated()).isTrue();
        assertThat(result.score()).isEqualTo(60); // total score 3P (60%) because gradingInstructionWithLimit was applied twice but only counts once
        assertThat(result.feedbacks()).hasSize(4);
        assertThat(findByReference(result.feedbacks(), feedbacks.getFirst().getReference()).credits()).isEqualTo(feedbacks.getFirst().getCredits());
        assertThat(findByReference(result.feedbacks(), feedbacks.get(1).getReference()).credits()).isEqualTo(feedbacks.get(1).getCredits());
        assertThat(result.assessmentNote().note()).isEqualTo("text");
        assertThat(result.assessor()).isEqualTo(result.assessmentNote().creator());

        CourseAssessmentDashboardDTO dashboard = request.get(
                "/api/course/courses/" + afterReleaseFileUploadExercise.getCourseViaExerciseGroupOrCourseMember().getId() + "/for-assessment-dashboard", HttpStatus.OK,
                CourseAssessmentDashboardDTO.class);
        CourseAssessmentDashboardDTO.AssessmentExerciseDTO exercise = dashboard.exercises().stream().filter(e -> "released".equals(e.title())).findFirst().orElseThrow();
        assertThat(exercise.numberOfAssessmentsOfCorrectionRounds()).hasSize(1);
        assertThat(exercise.numberOfAssessmentsOfCorrectionRounds().getFirst().inTime()).isEqualTo(1L);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    @CsvSource({ "INCLUDED_COMPLETELY,true", "INCLUDED_COMPLETELY,false", "INCLUDED_AS_BONUS,true", "INCLUDED_AS_BONUS,false", "NOT_INCLUDED,true", "INCLUDED_AS_BONUS,false" })
    void testManualAssessmentSubmitWithBonus(IncludedInOverallScore includedInOverallScore, boolean bonus) throws Exception {
        // setting up exercise
        afterReleaseFileUploadExercise.setIncludedInOverallScore(includedInOverallScore);
        afterReleaseFileUploadExercise.setMaxPoints(15.0);
        afterReleaseFileUploadExercise.setBonusPoints(bonus ? 15.0 : 0.0);
        exerciseRepository.save(afterReleaseFileUploadExercise);

        // setting up student submission
        FileUploadSubmission submission = ParticipationFactory.generateFileUploadSubmission(true);
        submission = fileUploadExerciseUtilService.addFileUploadSubmission(afterReleaseFileUploadExercise, submission, TEST_PREFIX + "student1");
        List<Feedback> feedbacks = new ArrayList<>();

        addAssessmentFeedbackAndCheckScore(submission, feedbacks, 3.75, 25.0);
        addAssessmentFeedbackAndCheckScore(submission, feedbacks, 7.5, 75.0);
        addAssessmentFeedbackAndCheckScore(submission, feedbacks, 7.5, bonus ? 125.0 : 100.0);

        if (bonus) {
            addAssessmentFeedbackAndCheckScore(submission, feedbacks, 7.5, 175.0);
            addAssessmentFeedbackAndCheckScore(submission, feedbacks, 15.0, 200.0);
        }
    }

    private void addAssessmentFeedbackAndCheckScore(FileUploadSubmission fileUploadSubmission, List<Feedback> feedbacks, Double pointsAwarded, Double expectedScore)
            throws Exception {
        var params = new LinkedMultiValueMap<String, String>();
        params.add("submit", "true");
        feedbacks.add(new Feedback().credits(pointsAwarded).type(FeedbackType.MANUAL_UNREFERENCED).detailText("gj"));
        FileUploadAssessmentInputDTO body = assessmentInput(feedbacks, "text");
        FileUploadResultDTO response = request.putWithResponseBodyAndParams(API_FILE_UPLOAD_SUBMISSIONS + fileUploadSubmission.getId() + "/feedback", body,
                FileUploadResultDTO.class, HttpStatus.OK, params);
        assertThat(response.score()).isEqualTo(expectedScore);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSubmitFileUploadAssessment_withResultOver100Percent() throws Exception {
        afterReleaseFileUploadExercise = (FileUploadExercise) exerciseUtilService.addMaxScoreAndBonusPointsToExercise(afterReleaseFileUploadExercise);
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        fileUploadSubmission = fileUploadExerciseUtilService.addFileUploadSubmission(afterReleaseFileUploadExercise, fileUploadSubmission, TEST_PREFIX + "student1");

        var params = new LinkedMultiValueMap<String, String>();
        params.add("submit", "true");
        List<Feedback> feedbacks = new ArrayList<>();
        // Check that result is over 100% -> 105
        feedbacks.add(new Feedback().credits(80.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 1"));
        feedbacks.add(new Feedback().credits(25.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 2"));
        FileUploadAssessmentInputDTO body = assessmentInput(feedbacks, "text");
        FileUploadResultDTO response = request.putWithResponseBodyAndParams(API_FILE_UPLOAD_SUBMISSIONS + fileUploadSubmission.getId() + "/feedback", body,
                FileUploadResultDTO.class, HttpStatus.OK, params);

        assertThat(response.score()).isEqualTo(105);

        // Check that result is capped to maximum of maxScore + bonus points -> 110
        feedbacks.add(new Feedback().credits(25.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 3"));
        body = assessmentInput(feedbacks, "text");
        response = request.putWithResponseBodyAndParams(API_FILE_UPLOAD_SUBMISSIONS + fileUploadSubmission.getId() + "/feedback", body, FileUploadResultDTO.class, HttpStatus.OK,
                params);
        Double offsetByTenThousandth = 0.0001;
        assertThat(response.score()).isEqualTo(110, Offset.offset(offsetByTenThousandth));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void testUpdateFileUploadAssessmentAfterComplaint_studentHidden() throws Exception {
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        fileUploadSubmission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessor(afterReleaseFileUploadExercise, fileUploadSubmission,
                TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        Result fileUploadAssessment = fileUploadSubmission.getLatestResult();
        Complaint complaint = new Complaint().result(fileUploadAssessment).complaintText("This is not fair");

        complaint = complaintRepository.save(complaint);

        ComplaintResponse complaintResponse = complaintUtilService.createInitialEmptyResponse(TEST_PREFIX + "tutor2", complaint);
        complaintResponse.getComplaint().setAccepted(false);
        complaintResponse.setResponseText("rejected");

        List<Feedback> feedbacks = ParticipationFactory.generateFeedback();
        final var assessmentUpdate = new FileUploadAssessmentUpdateDTO(feedbackInputDTOs(feedbacks),
                new FileUploadComplaintResponseInputDTO(complaintResponse.getId(), complaintResponse.getResponseText(), complaintResponse.getComplaint().isAccepted()), null);

        FileUploadResultDTO updatedResult = request.putWithResponseBody(API_FILE_UPLOAD_SUBMISSIONS + fileUploadSubmission.getId() + "/assessment-after-complaint",
                assessmentUpdate, FileUploadResultDTO.class, HttpStatus.OK);

        assertThat(updatedResult).as("updated result found").isNotNull();
        assertThat(updatedResult.submission().participation().participantName()).as("student name is hidden").isNull();
        assertThat(updatedResult.submission().participation().participantIdentifier()).as("student identifier is hidden").isNull();
        assertThat(updatedResult.feedbacks()).hasSize(3);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSaveFileUploadAssessment_studentHidden() throws Exception {
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        fileUploadSubmission = fileUploadExerciseUtilService.addFileUploadSubmission(afterReleaseFileUploadExercise, fileUploadSubmission, TEST_PREFIX + "student1");

        FileUploadAssessmentInputDTO body = assessmentInput(new ArrayList<>(), "text");
        FileUploadResultDTO result = request.putWithResponseBody(API_FILE_UPLOAD_SUBMISSIONS + fileUploadSubmission.getId() + "/feedback", body, FileUploadResultDTO.class,
                HttpStatus.OK);

        assertThat(result).as("saved result found").isNotNull();
        assertThat(result.rated()).isFalse();
        assertThat(result.submission().participation().participantName()).as("student name is hidden").isNull();
        assertThat(result.submission().participation().participantIdentifier()).as("student identifier is hidden").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSaveFileUploadAssessment_keepsEmptyDetailTextInResponses() throws Exception {
        FileUploadSubmission submission = fileUploadExerciseUtilService.addFileUploadSubmission(afterReleaseFileUploadExercise,
                ParticipationFactory.generateFileUploadSubmission(true), TEST_PREFIX + "student1");
        // A title without a description: the empty detail text tells the client that text is a title, not a legacy comment. The request DTO would leave it out.
        String body = """
                {"feedbacks": [{"text": "Encapsulation", "detailText": "", "credits": 1.0, "type": "MANUAL_UNREFERENCED"}]}
                """;

        FileUploadResultDTO savedResult = request.putWithResponseBody(API_FILE_UPLOAD_SUBMISSIONS + submission.getId() + "/feedback", body, FileUploadResultDTO.class,
                HttpStatus.OK, true);
        FileUploadResultDTO loadedResult = request.get(API_FILE_UPLOAD_SUBMISSIONS + submission.getId(), HttpStatus.OK, FileUploadSubmissionDTO.class).results().getFirst();

        for (FileUploadResultDTO result : List.of(savedResult, loadedResult)) {
            assertThat(result.feedbacks()).singleElement().satisfies(feedback -> {
                assertThat(feedback.text()).isEqualTo("Encapsulation");
                assertThat(feedback.detailText()).isNotNull().isEmpty();
            });
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSubmitFileUploadAssessment_studentHidden() throws Exception {
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        fileUploadSubmission = fileUploadExerciseUtilService.addFileUploadSubmission(afterReleaseFileUploadExercise, fileUploadSubmission, TEST_PREFIX + "student1");

        var params = new LinkedMultiValueMap<String, String>();
        params.add("submit", "true");
        List<Feedback> feedbacks = ParticipationFactory.generateFeedback();
        FileUploadAssessmentInputDTO body = assessmentInput(feedbacks, "text");

        FileUploadResultDTO result = request.putWithResponseBodyAndParams(API_FILE_UPLOAD_SUBMISSIONS + fileUploadSubmission.getId() + "/feedback", body, FileUploadResultDTO.class,
                HttpStatus.OK, params);

        assertThat(result).as("submitted result found").isNotNull();
        assertThat(result.rated()).isTrue();
        assertThat(result.submission().participation().participantName()).as("student name is hidden").isNull();
        assertThat(result.submission().participation().participantIdentifier()).as("student identifier is hidden").isNull();
        assertThat(result.feedbacks()).hasSize(3);
        assertThat(findByReference(result.feedbacks(), feedbacks.getFirst().getReference()).credits()).isEqualTo(feedbacks.getFirst().getCredits());
        assertThat(findByReference(result.feedbacks(), feedbacks.get(1).getReference()).credits()).isEqualTo(feedbacks.get(1).getCredits());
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

    private void assessmentDueDatePassed() {
        exerciseUtilService.updateAssessmentDueDate(afterReleaseFileUploadExercise.getId(), ZonedDateTime.now().minusSeconds(10));
    }

    private void overrideAssessment(String student, String originalAssessor, HttpStatus httpStatus, String submit, boolean originalAssessmentSubmitted) throws Exception {
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        fileUploadSubmission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessor(afterReleaseFileUploadExercise, fileUploadSubmission, student,
                originalAssessor);
        var lastResult = fileUploadSubmission.getLatestResult();
        assertThat(lastResult).isNotNull();
        lastResult.setCompletionDate(originalAssessmentSubmitted ? ZonedDateTime.now() : null);
        resultRepository.save(fileUploadSubmission.getLatestResult());
        var params = new LinkedMultiValueMap<String, String>();
        params.add("submit", submit);
        List<Feedback> feedbacks = ParticipationFactory.generateFeedback();
        FileUploadAssessmentInputDTO body = assessmentInput(feedbacks, "text");
        request.putWithResponseBodyAndParams(API_FILE_UPLOAD_SUBMISSIONS + fileUploadSubmission.getId() + "/feedback", body, FileUploadResultDTO.class, httpStatus, params);
    }

    private void cancelAssessment(HttpStatus expectedStatus) throws Exception {
        FileUploadSubmission submission = ParticipationFactory.generateFileUploadSubmission(true);
        submission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessor(afterReleaseFileUploadExercise, submission, TEST_PREFIX + "student1",
                TEST_PREFIX + "tutor1");
        assertThat(submission).isNotNull();
        var lastResult = submission.getLatestResult();
        assertThat(lastResult).isNotNull();
        participationUtilService.addSampleFeedbackToResults(lastResult);
        request.put(API_FILE_UPLOAD_SUBMISSIONS + submission.getId() + "/cancel-assessment", null, expectedStatus);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCancelOwnAssessmentAsStudent() throws Exception {
        cancelAssessment(HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testCancelOwnAssessmentAsTutor() throws Exception {
        cancelAssessment(HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void testCancelAssessmentOfOtherTutorAsTutor() throws Exception {
        cancelAssessment(HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCancelAssessmentOfOtherTutorAsInstructor() throws Exception {
        cancelAssessment(HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getOwnAssessmentAsStudent() throws Exception {
        FileUploadExercise assessedFileUploadExercise = ExerciseUtilService.findFileUploadExerciseWithTitle(course.getExercises(), "assessed");
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        fileUploadSubmission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessor(assessedFileUploadExercise, fileUploadSubmission,
                TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        FileUploadResultDTO result = request.get(API_FILE_UPLOAD_SUBMISSIONS + fileUploadSubmission.getId() + "/result", HttpStatus.OK, FileUploadResultDTO.class);
        assertThat(result.score()).isEqualTo(100D);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void getAssessmentOfOtherStudentAsStudent() throws Exception {
        FileUploadExercise assessedFileUploadExercise = ExerciseUtilService.findFileUploadExerciseWithTitle(course.getExercises(), "assessed");
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        fileUploadSubmission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessor(assessedFileUploadExercise, fileUploadSubmission,
                TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        request.get(API_FILE_UPLOAD_SUBMISSIONS + fileUploadSubmission.getId() + "/result", HttpStatus.FORBIDDEN, FileUploadResultDTO.class);
    }

    private FileUploadSubmission publishedResultSubmission(String owner) {
        var exercise = ExerciseUtilService.findFileUploadExerciseWithTitle(course.getExercises(), "assessed");
        var submission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessorFeedback(exercise, ParticipationFactory.generateFileUploadSubmission(true),
                TEST_PREFIX + owner, TEST_PREFIX + "tutor1", List.of(new Feedback().credits(2.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("Published feedback")));
        var result = resultRepository.findByIdWithEagerSubmissionAndFeedbackAndAssessmentNoteElseThrow(submission.getLatestResult().getId());
        var note = new AssessmentNote();
        note.setNote("Internal assessment note");
        note.setCreator(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        result.setAssessmentNote(note);
        resultRepository.saveAndFlush(result);
        return submission;
    }

    private void assertPublishedResult(FileUploadResultDTO result, FileUploadSubmission submission) {
        assertThat(result.id()).isEqualTo(submission.getLatestResult().getId());
        assertThat(result.score()).isEqualTo(100D);
        assertThat(result.completionDate().toInstant()).isEqualTo(submission.getLatestResult().getCompletionDate().toInstant());
        assertThat(result.feedbacks()).singleElement().satisfies(feedback -> assertThat(feedback.detailText()).isEqualTo("Published feedback"));
        assertThat(result.submission().id()).isEqualTo(submission.getId());
    }

    @ParameterizedTest
    @EnumSource(CourseRole.class)
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void fileResultOwnerAlwaysReceivesStudentProjection(CourseRole role) throws Exception {
        var submission = publishedResultSubmission("student1");
        var caller = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        userUtilService.unenrollUserFromCourse(caller, course);
        userUtilService.enrollUserInCourse(caller, course, role);
        var result = request.get(API_FILE_UPLOAD_SUBMISSIONS + submission.getId() + "/result", HttpStatus.OK, FileUploadResultDTO.class);
        assertPublishedResult(result, submission);
        assertThat(result.assessor()).isNull();
        assertThat(result.assessmentNote()).isNull();
        var stored = submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(submission.getId());
        assertThat(stored.getResults()).hasSize(1);
        assertThat(stored.getLatestResult().getAssessor().getLogin()).isEqualTo(TEST_PREFIX + "tutor1");
        assertThat(stored.getLatestResult().getAssessmentNote().getNote()).isEqualTo("Internal assessment note");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void fileResultInstructorCannotUseAnotherOwnersBaseRoute() throws Exception {
        var submission = publishedResultSubmission("student1");
        request.get(API_FILE_UPLOAD_SUBMISSIONS + submission.getId() + "/result", HttpStatus.FORBIDDEN, FileUploadResultDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void fileResultExplicitInstructorRetainsFullPublishedPayload() throws Exception {
        var submission = publishedResultSubmission("student1");
        var result = request.get(API_FILE_UPLOAD_SUBMISSIONS + submission.getId() + "/result/for-instructor", HttpStatus.OK, FileUploadResultDTO.class);
        assertPublishedResult(result, submission);
        assertThat(result.assessor().login()).isEqualTo(TEST_PREFIX + "tutor1");
        assertThat(result.assessmentNote().note()).isEqualTo("Internal assessment note");
    }

    @ParameterizedTest
    @EnumSource(CourseRole.class)
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void fileResultExplicitInstructorRequiresCurrentOwningCourseRole(CourseRole role) throws Exception {
        var submission = publishedResultSubmission("student1");
        var caller = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        userUtilService.unenrollUserFromCourse(caller, course);
        userUtilService.enrollUserInCourse(caller, course, role);
        var url = API_FILE_UPLOAD_SUBMISSIONS + submission.getId() + "/result";
        request.get(url + "/for-instructor", role == CourseRole.INSTRUCTOR ? HttpStatus.OK : HttpStatus.FORBIDDEN, FileUploadResultDTO.class);
        request.get(url, HttpStatus.FORBIDDEN, FileUploadResultDTO.class);
        userUtilService.unenrollUserFromCourse(caller, course);
        request.get(url + "/for-instructor", HttpStatus.FORBIDDEN, FileUploadResultDTO.class);
        userUtilService.enrollUserInCourse(caller, courseUtilService.addEnrolledEmptyCourse("foreignfileresult"), CourseRole.INSTRUCTOR);
        request.get(url + "/for-instructor", HttpStatus.FORBIDDEN, FileUploadResultDTO.class);
    }

    @ParameterizedTest
    @EnumSource(CourseRole.class)
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void fileResultDeniesForeignOwnerBeforeMissingResultState(CourseRole role) throws Exception {
        var submission = fileUploadExerciseUtilService.addFileUploadSubmission(afterReleaseFileUploadExercise, ParticipationFactory.generateFileUploadSubmission(true),
                TEST_PREFIX + "student1");
        var caller = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        userUtilService.unenrollUserFromCourse(caller, course);
        userUtilService.enrollUserInCourse(caller, course, role);
        var url = API_FILE_UPLOAD_SUBMISSIONS + submission.getId() + "/result";
        request.get(url, HttpStatus.FORBIDDEN, FileUploadResultDTO.class);
        request.get(url + "/for-instructor", role == CourseRole.INSTRUCTOR ? HttpStatus.NOT_FOUND : HttpStatus.FORBIDDEN, FileUploadResultDTO.class);
        assertThat(submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(submission.getId()).getResults()).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void fileResultAuthorizedOwnerStillGetsMissingResult() throws Exception {
        var submission = fileUploadExerciseUtilService.addFileUploadSubmission(afterReleaseFileUploadExercise, ParticipationFactory.generateFileUploadSubmission(true),
                TEST_PREFIX + "student1");
        request.get(API_FILE_UPLOAD_SUBMISSIONS + submission.getId() + "/result", HttpStatus.NOT_FOUND, FileUploadResultDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void fileResultRevokedOwnerCannotDiscoverMissingResult() throws Exception {
        var submission = fileUploadExerciseUtilService.addFileUploadSubmission(afterReleaseFileUploadExercise, ParticipationFactory.generateFileUploadSubmission(true),
                TEST_PREFIX + "student1");
        var url = API_FILE_UPLOAD_SUBMISSIONS + submission.getId() + "/result";
        request.get(url, HttpStatus.NOT_FOUND, FileUploadResultDTO.class);
        userUtilService.unenrollUserFromCourse(userUtilService.getUserByLogin(TEST_PREFIX + "student1"), course);
        request.get(url, HttpStatus.FORBIDDEN, FileUploadResultDTO.class);
        assertThat(submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(submission.getId()).getResults()).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void fileResultOwnerAndInstructorRetainStrictEligibility() throws Exception {
        var submission = publishedResultSubmission("instructor1");
        var exercise = submission.getParticipation().getExercise();
        var url = API_FILE_UPLOAD_SUBMISSIONS + submission.getId() + "/result";
        exerciseUtilService.updateAssessmentDueDate(exercise.getId(), ZonedDateTime.now().plusHours(1));
        for (var suffix : List.of("", "/for-instructor")) {
            request.get(url + suffix, HttpStatus.FORBIDDEN, FileUploadResultDTO.class);
        }
        exerciseUtilService.updateAssessmentDueDate(exercise.getId(), ZonedDateTime.now().minusHours(1));
        var result = resultRepository.findByIdElseThrow(submission.getLatestResult().getId());
        result.setCompletionDate(null);
        resultRepository.save(result);
        for (var suffix : List.of("", "/for-instructor")) {
            request.get(url + suffix, HttpStatus.FORBIDDEN, FileUploadResultDTO.class);
        }
        result.setCompletionDate(ZonedDateTime.now().minusHours(1));
        result.setAssessor(null);
        resultRepository.save(result);
        for (var suffix : List.of("", "/for-instructor")) {
            request.get(url + suffix, HttpStatus.FORBIDDEN, FileUploadResultDTO.class);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void fileResultOnlyExplicitInstructorRetainsExamTestRunException() throws Exception {
        var exam = examUtilService.addExamWithModellingAndTextAndFileUploadAndQuizAndProgramming(course);
        var exercise = exam.getExerciseGroups().stream().flatMap(group -> group.getExercises().stream()).filter(FileUploadExercise.class::isInstance)
                .map(FileUploadExercise.class::cast).findFirst().orElseThrow();
        var submission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessor(exercise, ParticipationFactory.generateFileUploadSubmission(true),
                TEST_PREFIX + "instructor1", TEST_PREFIX + "tutor1");
        var participation = studentParticipationRepository.findByIdElseThrow(submission.getParticipation().getId());
        participation.setTestRun(true);
        studentParticipationRepository.save(participation);
        var result = resultRepository.findByIdElseThrow(submission.getLatestResult().getId());
        result.setCompletionDate(null);
        resultRepository.save(result);
        var url = API_FILE_UPLOAD_SUBMISSIONS + submission.getId() + "/result";
        request.get(url, HttpStatus.FORBIDDEN, FileUploadResultDTO.class);
        assertThat(request.get(url + "/for-instructor", HttpStatus.OK, FileUploadResultDTO.class).id()).isEqualTo(result.getId());
        assertThat(resultRepository.findByIdElseThrow(result.getId()).getCompletionDate()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void fileResultTeamMemberKeepsOwnerAccess() throws Exception {
        var submission = publishedResultSubmission("student2");
        var exercise = submission.getParticipation().getExercise();
        exercise.setMode(ExerciseMode.TEAM);
        exerciseRepository.save(exercise);
        var team = teamUtilService.createTeam(Set.of(userUtilService.getUserByLogin(TEST_PREFIX + "student1"), userUtilService.getUserByLogin(TEST_PREFIX + "student2")),
                userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"), exercise, "resultteam");
        var participation = participationUtilService.addTeamParticipationForExercise(exercise, team.getId());
        submission.setParticipation(participation);
        submissionRepository.save(submission);
        var result = request.get(API_FILE_UPLOAD_SUBMISSIONS + submission.getId() + "/result", HttpStatus.OK, FileUploadResultDTO.class);
        assertPublishedResult(result, submission);
        assertThat(result.assessor()).isNull();
        assertThat(result.assessmentNote()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void multipleCorrectionRoundsForExam() throws Exception {
        // Setup exam with 2 correction rounds and a programming exercise
        ExerciseGroup exerciseGroup1 = new ExerciseGroup();
        Exam exam = examUtilService.addExam(course);
        exam.setNumberOfCorrectionRoundsInExam(2);
        exam.addExerciseGroup(exerciseGroup1);
        exam.setVisibleDate(ZonedDateTime.now().minusHours(3));
        exam.setStartDate(ZonedDateTime.now().minusHours(2));
        exam.setEndDate(ZonedDateTime.now().minusHours(1));
        exam = examRepository.save(exam);

        Exam examWithExerciseGroups = examRepository.findWithExerciseGroupsAndExercisesById(exam.getId()).orElseThrow();
        exerciseGroup1 = examWithExerciseGroups.getExerciseGroups().getFirst();
        FileUploadExercise exercise = FileUploadExerciseFactory.generateFileUploadExerciseForExam("test.pdf", exerciseGroup1);
        exercise = fileUploadExerciseRepository.save(exercise);
        exerciseGroup1.addExercise(exercise);

        // add student submission
        var submission = ParticipationFactory.generateFileUploadSubmission(true);
        submission = fileUploadExerciseUtilService.addFileUploadSubmission(exercise, submission, TEST_PREFIX + "student1");

        Participation studentParticipation = submission.getParticipation();

        var testRunSubmission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessor(exercise, ParticipationFactory.generateFileUploadSubmission(true),
                TEST_PREFIX + "student2", TEST_PREFIX + "tutor1");
        var testRunParticipation = (StudentParticipation) testRunSubmission.getParticipation();
        testRunParticipation.setTestRun(true);
        studentParticipationRepository.save(testRunParticipation);
        var assessedParticipationId = studentParticipation.getId();

        // request to manually assess latest submission (correction round: 0)
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("lock", "true");
        params.add("correction-round", "0");
        FileUploadSubmissionDTO submissionWithoutFirstAssessment = request.get("/api/fileupload/exercises/" + exercise.getId() + "/file-upload-submission-without-assessment",
                HttpStatus.OK, FileUploadSubmissionDTO.class, params);
        // verify that no new submission was created
        assertThat(submissionWithoutFirstAssessment.id()).isEqualTo(submission.getId());
        // verify that the lock has been set
        assertThat(submissionWithoutFirstAssessment.results()).hasSize(1);
        assertThat(submissionWithoutFirstAssessment.results().getFirst().assessor().login()).isEqualTo(TEST_PREFIX + "tutor1");
        assertThat(submissionWithoutFirstAssessment.results().getFirst().assessmentType()).isEqualTo(AssessmentType.MANUAL);

        // make sure that new result correctly appears inside the continue box
        LinkedMultiValueMap<String, String> paramsGetAssessedCR1Tutor1 = new LinkedMultiValueMap<>();
        paramsGetAssessedCR1Tutor1.add("correction-round", "0");
        var assessedSubmissionList = request.getList("/api/fileupload/exercises/" + exercise.getId() + "/file-upload-submissions/assessed-by-me", HttpStatus.OK,
                FileUploadSubmissionDTO.class, paramsGetAssessedCR1Tutor1);

        assertThat(assessedSubmissionList).hasSize(1);
        assertThat(assessedSubmissionList.getFirst().id()).isEqualTo(submissionWithoutFirstAssessment.id());
        assertThat(assessedSubmissionList.getFirst().results().getFirst().id()).isEqualTo(submissionWithoutFirstAssessment.results().getFirst().id());

        // assess submission and submit
        List<Feedback> feedbacks = ParticipationFactory.generateFeedback().stream().peek(feedback -> feedback.setDetailText("Good work here"))
                .collect(Collectors.toCollection(ArrayList::new));
        FileUploadAssessmentInputDTO body = assessmentInput(feedbacks, "text");
        params = new LinkedMultiValueMap<>();
        params.add("submit", "true");
        final FileUploadResultDTO firstSubmittedManualResult = request.putWithResponseBodyAndParams(
                API_FILE_UPLOAD_SUBMISSIONS + submissionWithoutFirstAssessment.id() + "/feedback", body, FileUploadResultDTO.class, HttpStatus.OK, params);

        // make sure that new result correctly appears after the assessment for first correction round
        assessedSubmissionList = request.getList("/api/fileupload/exercises/" + exercise.getId() + "/file-upload-submissions/assessed-by-me", HttpStatus.OK,
                FileUploadSubmissionDTO.class, paramsGetAssessedCR1Tutor1);

        assertThat(assessedSubmissionList).hasSize(1);
        assertThat(assessedSubmissionList.getFirst().id()).isEqualTo(submissionWithoutFirstAssessment.id());
        assertThat(assessedSubmissionList.getFirst().results().getFirst()).isNotNull();
        assertThat(firstSubmittedManualResult.assessor().login()).isEqualTo(TEST_PREFIX + "tutor1");

        // verify that the result contains the relationship
        assertThat(firstSubmittedManualResult).isNotNull();
        assertThat(firstSubmittedManualResult.submission().participation().id()).isEqualTo(studentParticipation.getId());

        // verify that the relationship between student participation,
        var databaseRelationshipStateOfResultsOverParticipation = studentParticipationRepository.findWithEagerSubmissionsAndResultsAssessorsById(studentParticipation.getId());
        assertThat(databaseRelationshipStateOfResultsOverParticipation).isPresent();
        var fetchedParticipation = databaseRelationshipStateOfResultsOverParticipation.get();

        assertThat(fetchedParticipation.getSubmissions()).hasSize(1);
        assertThat(fetchedParticipation.findLatestSubmission())
                .hasValueSatisfying(fetchedSubmission -> assertThat(fetchedSubmission.getId()).isEqualTo(submissionWithoutFirstAssessment.id()));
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
        paramsSecondCorrection.add("lock", "true");
        paramsSecondCorrection.add("correction-round", "1");

        final var submissionWithoutSecondAssessment = request.get("/api/fileupload/exercises/" + exercise.getId() + "/file-upload-submission-without-assessment", HttpStatus.OK,
                FileUploadSubmissionDTO.class, paramsSecondCorrection);

        // verify that the submission is not new
        assertThat(submissionWithoutSecondAssessment.id()).isEqualTo(submission.getId());
        // verify that the lock has been set
        assertThat(submissionWithoutSecondAssessment.results()).hasSize(2);
        assertThat(submissionWithoutSecondAssessment.results().getLast().assessor().login()).isEqualTo(TEST_PREFIX + "tutor2");
        assertThat(submissionWithoutSecondAssessment.results().getLast().assessmentType()).isEqualTo(AssessmentType.MANUAL);

        // verify that the relationship between student participation,
        databaseRelationshipStateOfResultsOverParticipation = studentParticipationRepository.findWithEagerSubmissionsAndResultsAssessorsById(studentParticipation.getId());
        assertThat(databaseRelationshipStateOfResultsOverParticipation).isPresent();
        fetchedParticipation = databaseRelationshipStateOfResultsOverParticipation.get();

        assertThat(fetchedParticipation.getSubmissions()).hasSize(1);
        assertThat(fetchedParticipation.findLatestSubmission())
                .hasValueSatisfying(fetchedSubmission -> assertThat(fetchedSubmission.getId()).isEqualTo(submissionWithoutSecondAssessment.id()));
        assertThat(participationUtilService.getResultsForParticipation(fetchedParticipation).stream().filter(result -> result.getCompletionDate() == null).findFirst())
                .hasValueSatisfying(result -> assertThat(result.getId()).isEqualTo(submissionWithoutSecondAssessment.results().getLast().id()));

        databaseRelationshipStateOfResultsOverSubmission = studentParticipationRepository.findAllWithEagerSubmissionsAndEagerResultsAndEagerAssessorByExerciseId(exercise.getId());
        assertThat(databaseRelationshipStateOfResultsOverSubmission).extracting(StudentParticipation::getId).containsExactlyInAnyOrder(assessedParticipationId,
                testRunParticipation.getId());
        fetchedParticipation = databaseRelationshipStateOfResultsOverSubmission.stream().filter(participation -> participation.getId().equals(assessedParticipationId)).findFirst()
                .orElseThrow();
        assertThat(fetchedParticipation.getSubmissions()).hasSize(1);
        assertThat(fetchedParticipation.findLatestSubmission()).isPresent();
        assertThat(fetchedParticipation.findLatestSubmission().orElseThrow().getResults()).hasSize(2);
        assertThat(fetchedParticipation.findLatestSubmission().orElseThrow().getLatestResult().getId()).isEqualTo(submissionWithoutSecondAssessment.results().getLast().id());

        // assess submission and submit
        feedbacks = ParticipationFactory.generateFeedback().stream().peek(feedback -> feedback.setDetailText("Good work here")).collect(Collectors.toCollection(ArrayList::new));
        params = new LinkedMultiValueMap<>();
        params.add("submit", "true");
        body = assessmentInput(feedbacks, "text");
        final var secondSubmittedManualResult = request.putWithResponseBodyAndParams(API_FILE_UPLOAD_SUBMISSIONS + submissionWithoutFirstAssessment.id() + "/feedback", body,
                FileUploadResultDTO.class, HttpStatus.OK, params);

        assertThat(secondSubmittedManualResult).isNotNull();

        // make sure that new result correctly appears after the assessment for second correction round
        LinkedMultiValueMap<String, String> paramsGetAssessedCR2 = new LinkedMultiValueMap<>();
        paramsGetAssessedCR2.add("correction-round", "1");
        assessedSubmissionList = request.getList("/api/fileupload/exercises/" + exercise.getId() + "/file-upload-submissions/assessed-by-me", HttpStatus.OK,
                FileUploadSubmissionDTO.class, paramsGetAssessedCR2);

        assertThat(assessedSubmissionList).hasSize(1);
        assertThat(assessedSubmissionList.getFirst().id()).isEqualTo(submissionWithoutSecondAssessment.id());
        // Only the result of the requested correction round comes back. The results used to be an ordered list whose
        // position carried the round, so a tutor who had assessed only the second round produced a null at index 0.
        assertThat(assessedSubmissionList.getFirst().results()).hasSize(1);
        assertThat(assessedSubmissionList.getFirst().results().getFirst().id()).isEqualTo(secondSubmittedManualResult.id());

        // make sure that they do not appear for the first correction round as the tutor only assessed the second correction round
        LinkedMultiValueMap<String, String> paramsGetAssessedCR1 = new LinkedMultiValueMap<>();
        paramsGetAssessedCR1.add("correction-round", "0");
        assessedSubmissionList = request.getList("/api/fileupload/exercises/" + exercise.getId() + "/file-upload-submissions/assessed-by-me", HttpStatus.OK,
                FileUploadSubmissionDTO.class, paramsGetAssessedCR1);

        assertThat(assessedSubmissionList).isEmpty();

        // Student should not have received a result over WebSocket as manual correction is ongoing
        verify(websocketMessagingService, never()).sendMessageToUser(notNull(), userTopic("/topic/newResults"), isA(ResultResponseDTO.class));
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testdeleteResult() throws Exception {
        Course course = exerciseUtilService.addCourseWithOneExerciseAndSubmissions(TEST_PREFIX, "file-upload", 1);
        Exercise exercise = exerciseRepository.findAllExercisesByCourseId(course.getId()).iterator().next();
        exerciseUtilService.addAssessmentToExercise(exercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor2"));
        exerciseUtilService.addAssessmentToExercise(exercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        exerciseUtilService.addAssessmentToExercise(exercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor2"));

        var submissions = participationUtilService.getAllSubmissionsOfExercise(exercise);
        Submission submission = submissions.getFirst();
        assertThat(submission.getResults()).hasSize(3);
        Result firstResult = submission.getFirstResult();
        Result lastResult = submission.getLatestResult();
        request.delete(
                "/api/fileupload/participations/" + submission.getParticipation().getId() + "/file-upload-submissions/" + submission.getId() + "/results/" + firstResult.getId(),
                HttpStatus.OK);
        submission = submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(submission.getId());
        assertThat(submission.getResults()).hasSize(2);
        assertThat(resultsInCreationOrder(submission).get(1)).isEqualTo(lastResult);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testdeleteResult_invalidResultSubmissionCombination() throws Exception {
        Course course = exerciseUtilService.addCourseWithOneExerciseAndSubmissions(TEST_PREFIX, "file-upload", 2);
        Exercise exercise = exerciseRepository.findAllExercisesByCourseId(course.getId()).iterator().next();
        exerciseUtilService.addAssessmentToExercise(exercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor2"));
        exerciseUtilService.addAssessmentToExercise(exercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        exerciseUtilService.addAssessmentToExercise(exercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor2"));

        var submissions = participationUtilService.getAllSubmissionsOfExercise(exercise);
        Submission submission1 = submissions.getFirst();
        Submission submission2 = submissions.get(1);

        assertThat(submission1.getResults()).hasSize(3);
        Result resultOfOtherSubmission = submission2.getLatestResult();
        Result lastResult = submission1.getLatestResult();
        assertThat(lastResult).isNotNull();
        assertThat(resultOfOtherSubmission).isNotNull();
        request.delete("/api/fileupload/participations/" + submission1.getParticipation().getId() + "/file-upload-submissions/" + submission1.getId() + "/results/"
                + resultOfOtherSubmission.getId(), HttpStatus.BAD_REQUEST);
        submission1 = submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(submission1.getId());
        assertThat(submission1.getResults()).hasSize(3);
        assertThat(resultsInCreationOrder(submission1).get(2)).isEqualTo(lastResult);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testdeleteResult_failAsResultHasAComplaint() throws Exception {
        Course course = exerciseUtilService.addCourseWithOneExerciseAndSubmissions(TEST_PREFIX, "file-upload", 1);
        Exercise exercise = exerciseRepository.findAllExercisesByCourseId(course.getId()).iterator().next();
        exerciseUtilService.addAssessmentToExercise(exercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor2"));
        exerciseUtilService.addAssessmentToExercise(exercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));

        var submissions = participationUtilService.getAllSubmissionsOfExercise(exercise);

        Submission submission = submissions.getFirst();
        complaintUtilService.addComplaintToSubmission(submission, TEST_PREFIX + "student1", ComplaintType.COMPLAINT);
        assertThat(submission.getResults()).hasSize(2);
        Result lastResult = submission.getLatestResult();
        assertThat(lastResult).isNotNull();
        request.delete(
                "/api/fileupload/participations/" + submission.getParticipation().getId() + "/file-upload-submissions/" + submission.getId() + "/results/" + lastResult.getId(),
                HttpStatus.BAD_REQUEST);
        submission = submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(submission.getId());
        assertThat(submission.getResults()).hasSize(2);
        assertThat(resultsInCreationOrder(submission).get(1)).isEqualTo(lastResult);
    }

    private static FileUploadAssessmentInputDTO assessmentInput(List<Feedback> feedbacks, String assessmentNote) {
        return new FileUploadAssessmentInputDTO(feedbackInputDTOs(feedbacks), assessmentNote);
    }

    private static List<FileUploadFeedbackInputDTO> feedbackInputDTOs(List<Feedback> feedbacks) {
        return feedbacks.stream()
                .map(feedback -> new FileUploadFeedbackInputDTO(feedback.getId(), feedback.getText(), feedback.getDetailText(), feedback.getReference(), feedback.getCredits(),
                        feedback.isPositive(), feedback.getType(), feedback.getVisibility(),
                        feedback.getGradingInstruction() != null ? GradingInstructionDTO.of(feedback.getGradingInstruction()) : null))
                .toList();
    }

    private static FileUploadFeedbackDTO findByReference(List<FileUploadFeedbackDTO> feedbacks, String reference) {
        return feedbacks.stream().filter(f -> reference.equals(f.reference())).findFirst().orElseThrow();
    }

    /**
     * The results of a submission in the order they were created. The submission's results are an unordered set, so a
     * test that cares about the order of creation has to say so; ids ascend with creation.
     */
    private static List<Result> resultsInCreationOrder(Submission submission) {
        return submission.getResults().stream().filter(Objects::nonNull).sorted(Comparator.comparing(Result::getId)).toList();
    }
}
