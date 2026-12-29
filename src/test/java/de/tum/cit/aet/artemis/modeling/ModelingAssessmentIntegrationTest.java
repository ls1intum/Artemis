package de.tum.cit.aet.artemis.modeling;

import static de.tum.cit.aet.artemis.core.util.TestResourceUtils.loadFileFromResources;
import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.userTopic;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.eq;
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
import java.util.Optional;
import java.util.Set;

import org.assertj.core.data.Offset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Complaint;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintResponse;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.assessment.domain.ExampleParticipation;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.domain.GradingInstruction;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.AssessmentLockLostDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackDTO;
import de.tum.cit.aet.artemis.assessment.dto.GradingInstructionDTO;
import de.tum.cit.aet.artemis.assessment.dto.ResultDTO;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;
import de.tum.cit.aet.artemis.assessment.repository.FeedbackRepository;
import de.tum.cit.aet.artemis.assessment.repository.GradingCriterionRepository;
import de.tum.cit.aet.artemis.assessment.service.AssessmentService;
import de.tum.cit.aet.artemis.assessment.service.AssessmentUpdate;
import de.tum.cit.aet.artemis.assessment.test_repository.ComplaintResponseTestRepository;
import de.tum.cit.aet.artemis.assessment.test_repository.ExampleParticipationTestRepository;
import de.tum.cit.aet.artemis.assessment.util.ComplaintUtilService;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseAssessmentDashboardDTO;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.service.ParticipationService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.modeling.domain.DiagramType;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.modeling.dto.ComplaintResponseRequestDTO;
import de.tum.cit.aet.artemis.modeling.dto.ModelingAssessmentDTO;
import de.tum.cit.aet.artemis.modeling.dto.ModelingAssessmentUpdateDTO;
import de.tum.cit.aet.artemis.modeling.dto.ModelingSubmissionResponseDTO;
import de.tum.cit.aet.artemis.modeling.test_repository.ModelingSubmissionTestRepository;
import de.tum.cit.aet.artemis.modeling.util.ModelingExerciseFactory;
import de.tum.cit.aet.artemis.modeling.util.ModelingExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

class ModelingAssessmentIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "modelingassessment";

    public static final String API_MODELING_SUBMISSIONS = "/api/modeling/modeling-submissions/";

    @Autowired
    private ModelingSubmissionTestRepository modelingSubmissionRepo;

    @Autowired
    private ParticipationService participationService;

    @Autowired
    private ExampleParticipationTestRepository exampleParticipationRepository;

    @Autowired
    private AssessmentService assessmentService;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepository;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @Autowired
    private ComplaintResponseTestRepository complaintResponseRepository;

    @Autowired
    private ComplaintRepository complaintRepository;

    @Autowired
    private FeedbackRepository feedbackRepository;

    @Autowired
    private GradingCriterionRepository gradingCriterionRepository;

    @Autowired
    private ModelingExerciseUtilService modelingExerciseUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private ComplaintUtilService complaintUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    private ModelingExercise classExercise;

    private ModelingExercise activityExercise;

    private ModelingExercise objectExercise;

    private ModelingExercise useCaseExercise;

    private ModelingSubmission modelingSubmission;

    private Result modelingAssessment;

    private String validModel;

    private Course course;

    private final double offsetByTenThousandth = 0.0001;

    @BeforeEach
    void initTestCase() throws Exception {
        userUtilService.addUsers(TEST_PREFIX, 6, 2, 0, 1);
        this.course = modelingExerciseUtilService.addEnrolledCourseWithDifferentModelingExercises(TEST_PREFIX);
        classExercise = ExerciseUtilService.findModelingExerciseWithTitle(course.getExercises(), "ClassDiagram");
        activityExercise = ExerciseUtilService.findModelingExerciseWithTitle(course.getExercises(), "ActivityDiagram");
        objectExercise = ExerciseUtilService.findModelingExerciseWithTitle(course.getExercises(), "ObjectDiagram");
        useCaseExercise = ExerciseUtilService.findModelingExerciseWithTitle(course.getExercises(), "UseCaseDiagram");

        validModel = loadFileFromResources("test-data/model-submission/model.54727.json");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testGetAssessmentBySubmissionId() throws Exception {
        saveModelingSubmissionAndAssessment(true);
        List<Feedback> feedback = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54727.v2.json");
        exerciseUtilService.updateAssessmentDueDate(classExercise.getId(), ZonedDateTime.now().minusHours(1));

        ResultDTO result = request.get(API_MODELING_SUBMISSIONS + modelingSubmission.getId() + "/result", HttpStatus.OK, ResultDTO.class);

        assertThat(result.rated()).as("rated has been set").isTrue();
        assertThat(result.score()).as("score has been calculated").isNotNull();
        assertThat(result.completionDate()).as("completion date has been set").isNotNull();
        // student fetches their own finished assessment -> assessor is filtered out (sensitive information)
        assertThat(result.assessor()).as("assessor is filtered out for students").isNull();
        assertThat(result.feedbacks()).as("all feedback has been returned").hasSameSizeAs(feedback);
        assertThat(result.feedbacks()).as("feedback type is MANUAL").extracting(FeedbackDTO::type).containsOnly(FeedbackType.MANUAL);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testGetAssessmentBySubmissionId_notFound() throws Exception {
        saveModelingSubmission();
        request.get(API_MODELING_SUBMISSIONS + modelingSubmission.getId() + "/result", HttpStatus.NOT_FOUND, ResultDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testGetAssessmentBySubmissionId_assessmentNotFinished_forbidden() throws Exception {
        saveModelingSubmissionAndAssessment(false);
        exerciseUtilService.updateAssessmentDueDate(classExercise.getId(), ZonedDateTime.now().minusHours(1));

        request.get(API_MODELING_SUBMISSIONS + modelingSubmission.getId() + "/result", HttpStatus.FORBIDDEN, ResultDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testGetAssessmentBySubmissionId_assessmentDueDateNotOver_forbidden() throws Exception {
        saveModelingSubmissionAndAssessment(true);

        request.get(API_MODELING_SUBMISSIONS + modelingSubmission.getId() + "/result", HttpStatus.FORBIDDEN, ResultDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2")
    void testGetAssessmentBySubmissionId_studentNotOwnerOfSubmission_forbidden() throws Exception {
        saveModelingSubmissionAndAssessment(true);
        exerciseUtilService.updateAssessmentDueDate(classExercise.getId(), ZonedDateTime.now().minusHours(1));

        request.get(API_MODELING_SUBMISSIONS + modelingSubmission.getId() + "/result", HttpStatus.FORBIDDEN, ResultDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void shouldReturnSpecificResultWhenResultIdProvided() throws Exception {
        // Create submission with model
        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.54727.json",
                TEST_PREFIX + "student1");

        // Add two assessments by different tutors to create multiple results
        exerciseUtilService.addAssessmentToExercise(classExercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        exerciseUtilService.addAssessmentToExercise(classExercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor2"));
        exerciseUtilService.updateAssessmentDueDate(classExercise.getId(), ZonedDateTime.now().minusHours(1));

        // Reload submission with results
        submission = modelingSubmissionRepo.findWithEagerResultById(submission.getId()).orElseThrow();

        // Verify we have 2 results
        assertThat(submission.getResults()).hasSize(2);

        // Get result IDs
        Result expectedFirstResult = submission.getFirstResult();
        Result expectedLatestResult = submission.getLatestResult();
        Long firstResultId = expectedFirstResult.getId();
        Long latestResultId = expectedLatestResult.getId();

        // Request specific result by ID (first result)
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("resultId", firstResultId.toString());
        ResultDTO actualFirstResult = request.get(
                API_MODELING_SUBMISSIONS + submission.getId() + "/result?"
                        + params.toSingleValueMap().entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).reduce((a, b) -> a + "&" + b).orElse(""),
                HttpStatus.OK, ResultDTO.class);

        assertThat(actualFirstResult.id()).isEqualTo(firstResultId);

        // Request specific result by ID (latest result)
        params.set("resultId", latestResultId.toString());
        ResultDTO actualLatestResult = request.get(
                API_MODELING_SUBMISSIONS + submission.getId() + "/result?"
                        + params.toSingleValueMap().entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).reduce((a, b) -> a + "&" + b).orElse(""),
                HttpStatus.OK, ResultDTO.class);

        assertThat(actualLatestResult.id()).isEqualTo(latestResultId);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void shouldReturn404WhenResultIdDoesNotExist() throws Exception {
        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.54727.json",
                TEST_PREFIX + "student1");
        exerciseUtilService.updateAssessmentDueDate(classExercise.getId(), ZonedDateTime.now().minusHours(1));

        long nonExistentResultId = Long.MAX_VALUE;
        request.get(API_MODELING_SUBMISSIONS + submission.getId() + "/result?resultId=" + nonExistentResultId, HttpStatus.NOT_FOUND, ResultDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void shouldReturn404WhenResultIdBelongsToDifferentSubmission() throws Exception {
        // Create student1's submission
        ModelingSubmission student1Submission = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.54727.json",
                TEST_PREFIX + "student1");

        // Create student2's submission with an assessment
        ModelingSubmission student2Submission = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.54727.json",
                TEST_PREFIX + "student2");
        exerciseUtilService.addAssessmentToExercise(classExercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        exerciseUtilService.updateAssessmentDueDate(classExercise.getId(), ZonedDateTime.now().minusHours(1));

        student2Submission = modelingSubmissionRepo.findWithEagerResultById(student2Submission.getId()).orElseThrow();
        Long student2ResultId = student2Submission.getLatestResult().getId();

        // Student1 requests their own submission but with student2's resultId - should be 404
        request.get(API_MODELING_SUBMISSIONS + student1Submission.getId() + "/result?resultId=" + student2ResultId, HttpStatus.NOT_FOUND, ResultDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSaveExampleAssessmentAsTutor_forbidden() throws Exception {
        ExampleParticipation storedExampleSubmission = participationUtilService
                .addExampleSubmission(participationUtilService.generateExampleSubmission(validModel, classExercise, true, true));
        List<Feedback> feedbackList = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54727.json");
        request.putWithResponseBody("/api/modeling/modeling-submissions/" + storedExampleSubmission.getId() + "/example-assessment", toFeedbackDTOs(feedbackList), ResultDTO.class,
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExampleAssessmentAsTutor() throws Exception {
        ExampleParticipation storedExampleSubmission = participationUtilService
                .addExampleSubmission(participationUtilService.generateExampleSubmission(validModel, classExercise, true, true));
        List<Feedback> feedbackList = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54727.json");
        queryInterceptor.startQueryCount();
        ResultDTO storedResult = request.putWithResponseBody("/api/modeling/modeling-submissions/" + storedExampleSubmission.getId() + "/example-assessment",
                toFeedbackDTOs(feedbackList), ResultDTO.class, HttpStatus.OK);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from long_feedback_text "));
        assertThat(storedResult.exampleResult()).as("stored result is flagged as example result").isTrue();
        assertThat(exampleParticipationRepository.findById(storedExampleSubmission.getId())).isPresent();
        // the tutor reads the example assessment
        userUtilService.changeUser(TEST_PREFIX + "tutor1");
        var result = request.get(
                "/api/modeling/exercises/" + classExercise.getId() + "/modeling-submissions/" + storedExampleSubmission.getSubmission().getId() + "/example-assessment",
                HttpStatus.OK, ResultDTO.class);
        // masked tutorial example result: the result id and only feedback id/reference/type survive; credits and detailText are stripped before mapping
        assertThat(result.id()).as("masked result keeps its id").isNotNull();
        assertThat(result.feedbacks()).isNotEmpty();
        for (FeedbackDTO feedback : result.feedbacks()) {
            assertThat(feedback.credits()).isNull();
            assertThat(feedback.detailText()).isNull();
            assertThat(feedback.reference()).isNotNull();
            assertThat(feedback.id()).isNotNull();
            assertThat(feedback.type()).isNotNull();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "own", "foreign", "missing" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void exampleAssessmentValidatesGradingInstructionOwnership(String instructionSource) throws Exception {
        boolean ownInstruction = instructionSource.equals("own");
        var example = participationUtilService.addExampleSubmission(participationUtilService.generateExampleSubmission(validModel, classExercise, true, true));
        var criteria = gradingCriterionRepository.saveAll(exerciseUtilService.addGradingInstructionsToExercise(ownInstruction ? classExercise : activityExercise));
        var instruction = criteria.stream().flatMap(criterion -> criterion.getStructuredGradingInstructions().stream()).filter(item -> item.getUsageCount() == 1).findFirst()
                .orElseThrow();
        var feedback = new Feedback().credits(1.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("structured feedback");
        feedback.setGradingInstruction(instruction);
        if (instructionSource.equals("missing")) {
            var missingInstruction = new GradingInstruction();
            missingInstruction.setId(Long.MAX_VALUE);
            feedback.setGradingInstruction(missingInstruction);
        }

        var repeatedFeedback = new Feedback().credits(1.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("repeated instruction");
        repeatedFeedback.setGradingInstruction(feedback.getGradingInstruction());

        var result = request.putWithResponseBody("/api/modeling/modeling-submissions/" + example.getId() + "/example-assessment",
                toFeedbackDTOs(List.of(feedback, repeatedFeedback)), ResultDTO.class, ownInstruction ? HttpStatus.OK : HttpStatus.BAD_REQUEST);

        if (ownInstruction) {
            assertThat(result.exampleResult()).isTrue();
            assertThat(result.score()).isEqualTo(100.0 / classExercise.getMaxPoints());
            assertThat(resultRepository.findByIdWithEagerFeedbacksElseThrow(result.id()).getFeedbacks()).hasSize(2)
                    .allSatisfy(item -> assertThat(item.getGradingInstruction().getId()).isEqualTo(instruction.getId()));
        }
        else {
            assertThat(modelingSubmissionRepo.findWithEagerResultById(example.getSubmission().getId()).orElseThrow().getResults()).isEmpty();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void assessmentCannotAttachInstructionToResultOfAnotherSubmission() throws Exception {
        var submission = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.54727.json", TEST_PREFIX + "student1");
        var otherSubmission = modelingExerciseUtilService.addModelingSubmissionFromResources(activityExercise, "test-data/model-submission/model.54727.json",
                TEST_PREFIX + "student2");
        var originalFeedback = new Feedback().credits(2.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("original assessment");
        var otherResult = participationUtilService.addResultToSubmission(AssessmentType.MANUAL, null, otherSubmission, TEST_PREFIX + "tutor1", List.of(originalFeedback));
        var originalFeedbackIds = otherResult.getFeedbacks().stream().map(Feedback::getId).toList();
        var criteria = gradingCriterionRepository.saveAll(exerciseUtilService.addGradingInstructionsToExercise(classExercise));
        var feedback = new Feedback().credits(1.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("instruction from the authorized exercise");
        feedback.setGradingInstruction(criteria.getFirst().getStructuredGradingInstructions().iterator().next());

        request.put(API_MODELING_SUBMISSIONS + submission.getId() + "/results/" + otherResult.getId() + "/assessment",
                new ModelingAssessmentDTO(toFeedbackDTOs(List.of(feedback)), null), HttpStatus.BAD_REQUEST);

        var unchangedResult = resultRepository.findByIdWithEagerSubmissionAndFeedbackAndAssessmentNoteElseThrow(otherResult.getId());
        assertThat(unchangedResult.getExerciseId()).isEqualTo(activityExercise.getId());
        assertThat(unchangedResult.getSubmission().getId()).isEqualTo(otherSubmission.getId());
        assertThat(unchangedResult.getFeedbacks()).extracting(Feedback::getId).containsExactlyInAnyOrderElementsOf(originalFeedbackIds);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExampleAssessmentAsTutorNoTutorial() throws Exception {
        ExampleParticipation storedExampleSubmission = participationUtilService
                .addExampleSubmission(participationUtilService.generateExampleSubmission(validModel, classExercise, true, false));
        List<Feedback> feedbackList = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54727.json");
        ResultDTO storedResult = request.putWithResponseBody("/api/modeling/modeling-submissions/" + storedExampleSubmission.getId() + "/example-assessment",
                toFeedbackDTOs(feedbackList), ResultDTO.class, HttpStatus.OK);
        assertThat(storedResult.exampleResult()).as("stored result is flagged as example result").isTrue();
        assertThat(exampleParticipationRepository.findById(storedExampleSubmission.getId())).isPresent();
        userUtilService.changeUser(TEST_PREFIX + "tutor1");
        request.get("/api/modeling/exercises/" + classExercise.getId() + "/modeling-submissions/" + storedExampleSubmission.getSubmission().getId() + "/example-assessment",
                HttpStatus.OK, ResultDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExampleAssessmentAsInstructor() throws Exception {
        ExampleParticipation storedExampleSubmission = participationUtilService
                .addExampleSubmission(participationUtilService.generateExampleSubmission(validModel, classExercise, true, true));
        List<Feedback> feedbackList = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54727.json");
        ResultDTO storedResult = request.putWithResponseBody("/api/modeling/modeling-submissions/" + storedExampleSubmission.getId() + "/example-assessment",
                toFeedbackDTOs(feedbackList), ResultDTO.class, HttpStatus.OK);
        assertThat(storedResult.exampleResult()).as("stored result is flagged as example result").isTrue();
        assertThat(exampleParticipationRepository.findById(storedExampleSubmission.getId())).isPresent();
        request.get("/api/modeling/exercises/" + classExercise.getId() + "/modeling-submissions/" + storedExampleSubmission.getSubmission().getId() + "/example-assessment",
                HttpStatus.OK, ResultDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testManualAssessmentSubmitAsStudent() throws Exception {
        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.54727.json",
                TEST_PREFIX + "student1");
        List<Feedback> feedbacks = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54727.json");
        createAssessment(submission, feedbacks, "/assessment?submit=true", HttpStatus.FORBIDDEN);
        Optional<Result> storedResult = resultRepository.findDistinctBySubmissionId(submission.getId());
        assertThat(storedResult).as("result is not saved").isNotPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testManualAssessmentSave_ownSubmission_forbidden() throws Exception {
        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.54727.json",
                TEST_PREFIX + "tutor1");
        List<Feedback> feedbacks = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54727.json");

        createAssessment(submission, feedbacks, "/assessment", HttpStatus.FORBIDDEN);

        assertThat(resultRepository.findDistinctBySubmissionId(submission.getId())).as("result is not saved").isNotPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testManualAssessmentSave() throws Exception {
        User assessor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.54727.json",
                TEST_PREFIX + "student1");

        List<Feedback> feedbacks = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54727.json");

        createAssessment(submission, feedbacks, "/assessment", HttpStatus.OK);

        ModelingSubmission storedSubmission = modelingSubmissionRepo.findWithEagerResultById(submission.getId()).orElseThrow();
        Result storedResult = resultRepository.findByIdWithEagerFeedbacksAndAssessor(storedSubmission.getLatestResult().getId()).orElseThrow();
        participationUtilService.checkFeedbackCorrectlyStored(feedbacks, storedResult.getFeedbacks(), FeedbackType.MANUAL);
        checkAssessmentNotFinished(storedResult, assessor);
        assertThat(storedResult.getSubmission().getParticipation()).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testManualAssessmentSave_keepsEmptyDetailTextInResponses() throws Exception {
        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.54727.json",
                TEST_PREFIX + "student1");
        List<Feedback> feedbacks = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54727.json");
        // A title without a description: the empty detail text tells the client that text is a title, not a legacy comment.
        Feedback titledFeedback = feedbacks.getFirst().text("Missing abstraction").detailText("");

        ResultDTO savedResult = request.putWithResponseBody(API_MODELING_SUBMISSIONS + submission.getId() + "/results/0/assessment?submit=true",
                new ModelingAssessmentDTO(toFeedbackDTOs(feedbacks), null), ResultDTO.class, HttpStatus.OK);
        // Only the student can load the result through this route, once the assessment is released.
        exerciseUtilService.updateAssessmentDueDate(classExercise.getId(), ZonedDateTime.now().minusHours(1));
        userUtilService.changeUser(TEST_PREFIX + "student1");
        ResultDTO loadedResult = request.get(API_MODELING_SUBMISSIONS + submission.getId() + "/result", HttpStatus.OK, ResultDTO.class);

        for (ResultDTO result : List.of(savedResult, loadedResult)) {
            FeedbackDTO feedback = result.feedbacks().stream().filter(candidate -> titledFeedback.getReference().equals(candidate.reference())).findFirst().orElseThrow();
            assertThat(feedback.text()).isEqualTo("Missing abstraction");
            assertThat(feedback.detailText()).isNotNull().isEmpty();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testManualAssessmentSave_creditsOutOfBounds() throws Exception {
        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.54727.json",
                TEST_PREFIX + "student1");
        List<Feedback> feedbacks = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54727.json");
        feedbacks.getFirst().setCredits(Feedback.MAX_MANUAL_CREDITS + 0.5);

        createAssessment(submission, feedbacks, "/assessment", HttpStatus.BAD_REQUEST);

        feedbacks.getFirst().setCredits(-Feedback.MAX_MANUAL_CREDITS - 0.5);
        var response = request
                .performMvcRequest(put(API_MODELING_SUBMISSIONS + submission.getId() + "/results/0/assessment").contentType(MediaType.APPLICATION_JSON)
                        .content(request.getObjectMapper().writeValueAsString(new ModelingAssessmentDTO(toFeedbackDTOs(feedbacks), "text"))))
                .andExpect(status().isBadRequest()).andReturn().getResponse();
        // The assessment editors show this error themselves, so the global alert must not repeat it.
        assertThat(response.getContentAsString()).contains("\"errorKey\":\"feedbackCreditsOutOfBounds\"").contains("\"skipAlert\":true");

        assertThat(resultRepository.findDistinctBySubmissionId(submission.getId())).as("no result is saved for a refused assessment").isNotPresent();

        feedbacks.getFirst().setCredits((double) Feedback.MAX_MANUAL_CREDITS);
        createAssessment(submission, feedbacks, "/assessment", HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testManualAssessmentSave_creditsOutOfBoundsNotExemptedByClientData() throws Exception {
        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.54727.json",
                TEST_PREFIX + "student1");
        var criteria = gradingCriterionRepository.saveAll(exerciseUtilService.addGradingInstructionsToExercise(classExercise));
        var instruction = criteria.getFirst().getStructuredGradingInstructions().iterator().next();

        // a linked feedback whose credits differ from the stored instruction would still count its own credits
        var linkedFeedback = new Feedback().credits(1000.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("linked with other credits");
        linkedFeedback.setGradingInstruction(instruction);
        createAssessment(submission, List.of(linkedFeedback), "/assessment", HttpStatus.BAD_REQUEST);

        // a new automatic feedback is sent by the client, not computed by the server
        var automaticFeedback = new Feedback().credits(Feedback.MAX_MANUAL_CREDITS + 1.0).type(FeedbackType.AUTOMATIC).detailText("client automatic feedback");
        createAssessment(submission, List.of(automaticFeedback), "/assessment", HttpStatus.BAD_REQUEST);

        // a new automatic feedback with the marker of a static code analysis finding is still sent by the client
        var markedFeedback = new Feedback().credits(1000.0).type(FeedbackType.AUTOMATIC).text(Feedback.STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER + "fake");
        createAssessment(submission, List.of(markedFeedback), "/assessment", HttpStatus.BAD_REQUEST);

        var notANumberFeedback = new Feedback().credits(Double.NaN).type(FeedbackType.MANUAL_UNREFERENCED).detailText("not a number");
        createAssessment(submission, List.of(notANumberFeedback), "/assessment", HttpStatus.BAD_REQUEST);

        assertThat(resultRepository.findDistinctBySubmissionId(submission.getId())).as("no result is saved for a refused assessment").isNotPresent();

        linkedFeedback.setCredits(instruction.getCredits());
        createAssessment(submission, List.of(linkedFeedback), "/assessment", HttpStatus.OK);

        // a stored manual feedback relabelled as automatic is not a stored automatic feedback
        var storedResult = resultRepository.findDistinctBySubmissionId(submission.getId()).orElseThrow();
        var storedFeedback = resultRepository.findByIdWithEagerSubmissionAndFeedbackAndAssessmentNoteElseThrow(storedResult.getId()).getFeedbacks().iterator().next();
        storedFeedback.setGradingInstruction(null);
        storedFeedback.setType(FeedbackType.AUTOMATIC);
        storedFeedback.setCredits(1000.0);
        request.put(API_MODELING_SUBMISSIONS + submission.getId() + "/results/" + storedResult.getId() + "/assessment",
                new ModelingAssessmentDTO(toFeedbackDTOs(List.of(storedFeedback)), null), HttpStatus.BAD_REQUEST);

        // a stored automatic feedback sent as manual would be saved as a manual feedback with these credits
        var storedAutomatic = participationUtilService
                .addFeedbackToResult(new Feedback().credits(150.0).type(FeedbackType.AUTOMATIC).text("automatic"),
                        resultRepository.findByIdWithEagerSubmissionAndFeedbackAndAssessmentNoteElseThrow(storedResult.getId()))
                .getFeedbacks().stream().filter(feedback -> feedback.getType() == FeedbackType.AUTOMATIC).findFirst().orElseThrow();
        storedAutomatic.setType(FeedbackType.MANUAL);
        request.put(API_MODELING_SUBMISSIONS + submission.getId() + "/results/" + storedResult.getId() + "/assessment",
                new ModelingAssessmentDTO(toFeedbackDTOs(List.of(storedAutomatic)), null), HttpStatus.BAD_REQUEST);
        storedAutomatic.setType(FeedbackType.AUTOMATIC);
        request.put(API_MODELING_SUBMISSIONS + submission.getId() + "/results/" + storedResult.getId() + "/assessment",
                new ModelingAssessmentDTO(toFeedbackDTOs(List.of(storedAutomatic)), null), HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testManualAssessmentSubmit_classDiagram() throws Exception {
        User assessor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.54727.json",
                TEST_PREFIX + "student1");
        List<Feedback> feedbacks = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54727.json");

        createAssessment(submission, feedbacks, "/assessment?submit=true", HttpStatus.OK);

        ModelingSubmission storedSubmission = modelingSubmissionRepo.findWithEagerResultById(submission.getId()).orElseThrow();
        Result storedResult = resultRepository.findByIdWithEagerFeedbacksAndAssessor(storedSubmission.getLatestResult().getId()).orElseThrow();
        participationUtilService.checkFeedbackCorrectlyStored(feedbacks, storedResult.getFeedbacks(), FeedbackType.MANUAL);
        checkAssessmentFinished(storedResult, assessor);
        assertThat(storedResult.getSubmission().getParticipation()).isNotNull();

        CourseAssessmentDashboardDTO dashboard = request.get("/api/course/courses/" + this.course.getId() + "/for-assessment-dashboard", HttpStatus.OK,
                CourseAssessmentDashboardDTO.class);
        CourseAssessmentDashboardDTO.AssessmentExerciseDTO exercise = dashboard.exercises().stream().filter(e -> "ClassDiagram".equals(e.title())).findFirst().orElseThrow();
        assertThat(exercise.numberOfAssessmentsOfCorrectionRounds()).hasSize(1);
        assertThat(exercise.numberOfAssessmentsOfCorrectionRounds().getFirst().inTime()).isEqualTo(1L);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testManualAssessmentSubmit_activityDiagram() throws Exception {
        User assessor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(activityExercise, "test-data/model-submission/example-activity-diagram.json",
                TEST_PREFIX + "student1");

        List<Feedback> feedbacks = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/example-activity-assessment.json");
        createAssessment(submission, feedbacks, "/assessment?submit=true", HttpStatus.OK);

        ModelingSubmission storedSubmission = modelingSubmissionRepo.findWithEagerResultById(submission.getId()).orElseThrow();
        Result storedResult = resultRepository.findByIdWithEagerFeedbacksAndAssessor(storedSubmission.getLatestResult().getId()).orElseThrow();
        participationUtilService.checkFeedbackCorrectlyStored(feedbacks, storedResult.getFeedbacks(), FeedbackType.MANUAL);
        checkAssessmentFinished(storedResult, assessor);
        assertThat(storedResult.getSubmission().getParticipation()).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testManualAssessmentSubmit_objectDiagram() throws Exception {
        User assessor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(objectExercise, "test-data/model-submission/object-model.json",
                TEST_PREFIX + "student1");

        List<Feedback> feedbacks = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/object-assessment.json");
        createAssessment(submission, feedbacks, "/assessment?submit=true", HttpStatus.OK);

        ModelingSubmission storedSubmission = modelingSubmissionRepo.findWithEagerResultById(submission.getId()).orElseThrow();
        Result storedResult = resultRepository.findByIdWithEagerFeedbacksAndAssessor(storedSubmission.getLatestResult().getId()).orElseThrow();
        participationUtilService.checkFeedbackCorrectlyStored(feedbacks, storedResult.getFeedbacks(), FeedbackType.MANUAL);
        checkAssessmentFinished(storedResult, assessor);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testManualAssessmentSubmit_useCaseDiagram() throws Exception {
        User assessor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(useCaseExercise, "test-data/model-submission/use-case-model.json",
                TEST_PREFIX + "student1");

        List<Feedback> feedbacks = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/use-case-assessment.json");
        createAssessment(submission, feedbacks, "/assessment?submit=true", HttpStatus.OK);

        ModelingSubmission storedSubmission = modelingSubmissionRepo.findWithEagerResultById(submission.getId()).orElseThrow();
        Result storedResult = resultRepository.findByIdWithEagerFeedbacksAndAssessor(storedSubmission.getLatestResult().getId()).orElseThrow();
        participationUtilService.checkFeedbackCorrectlyStored(feedbacks, storedResult.getFeedbacks(), FeedbackType.MANUAL);
        checkAssessmentFinished(storedResult, assessor);
        assertThat(storedResult.getSubmission().getParticipation()).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testManualAssessmentSaveAndSubmit() throws Exception {
        User assessor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.54727.json",
                TEST_PREFIX + "student1");

        List<Feedback> feedbacks = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54727.json");
        createAssessment(submission, feedbacks, "/assessment", HttpStatus.OK);

        ModelingSubmission storedSubmission = modelingSubmissionRepo.findWithEagerResultById(submission.getId()).orElseThrow();
        Result storedResult = resultRepository.findByIdWithEagerFeedbacksAndAssessor(storedSubmission.getLatestResult().getId()).orElseThrow();
        participationUtilService.checkFeedbackCorrectlyStored(feedbacks, storedResult.getFeedbacks(), FeedbackType.MANUAL);
        checkAssessmentNotFinished(storedResult, assessor);

        feedbacks = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54727.v2.json");
        createAssessment(submission, feedbacks, "/assessment?submit=true", HttpStatus.OK);

        storedSubmission = modelingSubmissionRepo.findWithEagerResultById(submission.getId()).orElseThrow();
        storedResult = resultRepository.findByIdWithEagerFeedbacksAndAssessor(storedSubmission.getLatestResult().getId()).orElseThrow();
        participationUtilService.checkFeedbackCorrectlyStored(feedbacks, storedResult.getFeedbacks(), FeedbackType.MANUAL);
        checkAssessmentFinished(storedResult, assessor);
        assertThat(storedResult.getSubmission().getParticipation()).isNotNull();
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    @CsvSource({ "INCLUDED_COMPLETELY,true", "INCLUDED_COMPLETELY,false", "INCLUDED_AS_BONUS,true", "INCLUDED_AS_BONUS,false", "NOT_INCLUDED,true", "INCLUDED_AS_BONUS,false" })
    void testManualAssessmentSubmit(IncludedInOverallScore includedInOverallScore, boolean bonus) throws Exception {
        // setting up exercise
        useCaseExercise.setIncludedInOverallScore(includedInOverallScore);
        useCaseExercise.setMaxPoints(10.0);
        useCaseExercise.setBonusPoints(bonus ? 10.0 : 0.0);
        exerciseRepository.save(useCaseExercise);

        // setting up student submission
        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(useCaseExercise, "test-data/model-submission/use-case-model.json",
                TEST_PREFIX + "student1");
        List<Feedback> feedbacks = new ArrayList<>();

        addAssessmentFeedbackAndCheckScore(submission, feedbacks, 0.0, 0.0);
        addAssessmentFeedbackAndCheckScore(submission, feedbacks, -1.0, 0.0);
        addAssessmentFeedbackAndCheckScore(submission, feedbacks, 1.0, 0.0);
        addAssessmentFeedbackAndCheckScore(submission, feedbacks, 5.0, 50.0);
        addAssessmentFeedbackAndCheckScore(submission, feedbacks, -2.5, 25.0);
        addAssessmentFeedbackAndCheckScore(submission, feedbacks, 15.0, bonus ? 175.0 : 100.0);

        if (bonus) {
            addAssessmentFeedbackAndCheckScore(submission, feedbacks, 5.0, 200.0);
            addAssessmentFeedbackAndCheckScore(submission, feedbacks, 5.0, 200.0);
        }
    }

    private void addAssessmentFeedbackAndCheckScore(ModelingSubmission submission, List<Feedback> feedbacks, Double pointsAwarded, Double expectedScore) throws Exception {
        feedbacks.add(new Feedback().credits(pointsAwarded).type(FeedbackType.MANUAL_UNREFERENCED).detailText("gj"));
        queryInterceptor.startQueryCount();
        createAssessment(submission, feedbacks, "/assessment?submit=true", HttpStatus.OK);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from feedback ") && sql.contains(".id=?"));
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from assessment_note ")).hasSizeLessThanOrEqualTo(2);
        ModelingSubmission storedSubmission = modelingSubmissionRepo.findWithEagerResultById(submission.getId()).orElseThrow();
        Result storedResult = resultRepository.findByIdWithEagerFeedbacksAndAssessor(storedSubmission.getLatestResult().getId()).orElseThrow();
        assertThat(storedResult.getScore()).isEqualTo(expectedScore, Offset.offset(offsetByTenThousandth));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testManualAssessmentSubmit_withResultOver100Percent() throws Exception {
        useCaseExercise = (ModelingExercise) exerciseUtilService.addMaxScoreAndBonusPointsToExercise(useCaseExercise);
        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(useCaseExercise, "test-data/model-submission/use-case-model.json",
                TEST_PREFIX + "student1");

        List<Feedback> feedbacks = new ArrayList<>();
        // Check that result is over 100% -> 105
        feedbacks.add(new Feedback().credits(80.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 1"));
        feedbacks.add(new Feedback().credits(25.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 2"));

        createAssessment(submission, feedbacks, "/assessment?submit=true", HttpStatus.OK);

        ModelingSubmission storedSubmission = modelingSubmissionRepo.findWithEagerResultById(submission.getId()).orElseThrow();
        Result storedResult = resultRepository.findByIdWithEagerFeedbacksAndAssessor(storedSubmission.getLatestResult().getId()).orElseThrow();

        assertThat(storedResult.getScore()).isEqualTo(105);

        // Check that result is capped to maximum of maxScore + bonus points -> 110
        feedbacks.add(new Feedback().credits(20.00).type(FeedbackType.MANUAL_UNREFERENCED).detailText("nice submission 3"));

        createAssessment(submission, feedbacks, "/assessment?submit=true", HttpStatus.OK);

        storedSubmission = modelingSubmissionRepo.findWithEagerResultById(submission.getId()).orElseThrow();
        storedResult = resultRepository.findByIdWithEagerFeedbacksAndAssessor(storedSubmission.getLatestResult().getId()).orElseThrow();

        assertThat(storedResult.getScore()).isEqualTo(110, Offset.offset(offsetByTenThousandth));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testOverrideAutomaticAssessment_existingManualAssessmentDoesNotChange() throws Exception {
        Feedback originalFeedback = new Feedback().credits(1.0).text("some feedback text").reference("Class:6aba5764-d102-4740-9675-b2bd0a4f2123");
        Feedback changedFeedback = new Feedback().credits(2.0).text("another text").reference("Class:6aba5764-d102-4740-9675-b2bd0a4f2123");
        modelingSubmission = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.one-element.json",
                TEST_PREFIX + "student1");
        ModelingSubmission modelingSubmission2 = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.one-element.json",
                TEST_PREFIX + "student2");
        createAssessment(modelingSubmission, List.of(originalFeedback), "/assessment?submit=true", HttpStatus.OK);

        createAssessment(modelingSubmission2, List.of(changedFeedback), "/assessment?submit=true", HttpStatus.OK);

        modelingAssessment = resultRepository.findDistinctWithFeedbackBySubmissionId(modelingSubmission2.getId()).orElseThrow();
        assertThat(modelingAssessment.getFeedbacks()).as("assessment is correctly stored").hasSize(1);
        Feedback storedChangedFeedback = modelingAssessment.getFeedbacks().iterator().next();
        assertThat(storedChangedFeedback.getCredits()).as("feedback credits are correct").isEqualTo(changedFeedback.getCredits());
        assertThat(storedChangedFeedback.getText()).as("feedback text are correct").isEqualTo(changedFeedback.getText());
        modelingAssessment = resultRepository.findDistinctWithFeedbackBySubmissionId(modelingSubmission.getId()).orElseThrow();
        assertThat(modelingAssessment.getFeedbacks()).as("existing manual assessment has correct amount of feedback").hasSize(1);
        Feedback storedOriginalFeedback = modelingAssessment.getFeedbacks().iterator().next();
        assertThat(storedOriginalFeedback.getCredits()).as("existing manual assessment did not change credits").isEqualTo(originalFeedback.getCredits());
        assertThat(storedOriginalFeedback.getText()).as("existing manual assessment did not change text").isEqualTo(originalFeedback.getText());
    }

    private void checkAssessmentNotFinished(Result storedResult, User assessor) {
        assertThat(storedResult.isRated()).as("rated has not been set").isFalse();
        assertThat(storedResult.getScore()).as("score has not been calculated").isNull();
        assertThat(storedResult.getAssessor()).as("Assessor has been set").isEqualTo(assessor);
        assertThat(storedResult.getCompletionDate()).as("completion date has not been set").isNull();
    }

    private void checkAssessmentFinished(Result storedResult, User assessor) {
        assertThat(storedResult.isRated()).as("rated has been set").isTrue();
        assertThat(storedResult.getScore()).as("score has been calculated").isNotNull();
        assertThat(storedResult.getAssessor()).as("Assessor has been set").isEqualTo(assessor);
        assertThat(storedResult.getCompletionDate()).as("completion date has been set").isNotNull();
    }

    private void checkAutomaticAssessment(Result storedResult) {
        assertThat(storedResult.isRated()).as("rated has not been set").isFalse();
        assertThat(storedResult.getScore()).as("score has not been calculated").isNull();
        assertThat(storedResult.getAssessor()).as("assessor has not been set").isNull();
        assertThat(storedResult.getCompletionDate()).as("completion date has not been set").isNull();
        assertThat(storedResult.getAssessmentType()).as("result type is SEMI AUTOMATIC").isEqualTo(AssessmentType.SEMI_AUTOMATIC);
    }

    private void saveModelingSubmission() throws Exception {
        modelingSubmission = ParticipationFactory.generateModelingSubmission(loadFileFromResources("test-data/model-submission/model.54727.json"), true);
        modelingSubmission = modelingExerciseUtilService.addModelingSubmission(classExercise, modelingSubmission, TEST_PREFIX + "student1");
    }

    private void saveModelingSubmissionAndAssessment(boolean submitAssessment) throws Exception {
        modelingSubmission = ParticipationFactory.generateModelingSubmission(loadFileFromResources("test-data/model-submission/model.54727.json"), true);
        modelingSubmission = modelingExerciseUtilService.addModelingSubmission(classExercise, modelingSubmission, TEST_PREFIX + "student1");
        modelingAssessment = modelingExerciseUtilService.addModelingAssessmentForSubmission(classExercise, modelingSubmission,
                "test-data/model-assessment/assessment.54727.v2.json", TEST_PREFIX + "tutor1", submitAssessment);
    }

    private void saveModelingSubmissionAndAssessment_activityDiagram(boolean submitAssessment) throws Exception {
        modelingSubmission = ParticipationFactory.generateModelingSubmission(loadFileFromResources("test-data/model-submission/example-activity-diagram.json"), true);
        modelingSubmission = modelingExerciseUtilService.addModelingSubmission(activityExercise, modelingSubmission, TEST_PREFIX + "student1");
        modelingAssessment = modelingExerciseUtilService.addModelingAssessmentForSubmission(activityExercise, modelingSubmission,
                "test-data/model-assessment/example-activity-assessment.json", TEST_PREFIX + "tutor1", submitAssessment);
    }

    private void cancelAssessment(HttpStatus expectedStatus) throws Exception {
        modelingSubmission = ParticipationFactory.generateModelingSubmission(loadFileFromResources("test-data/model-submission/example-activity-diagram.json"), true);
        modelingSubmission = modelingExerciseUtilService.addModelingSubmission(activityExercise, modelingSubmission, TEST_PREFIX + "student1");
        modelingAssessment = modelingExerciseUtilService.addModelingAssessmentForSubmission(activityExercise, modelingSubmission, TEST_PREFIX + "tutor1", false);
        request.put(API_MODELING_SUBMISSIONS + modelingSubmission.getId() + "/cancel-assessment", null, expectedStatus);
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
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void cancelAssessmentOfOtherTutorAsInstructor_tellsTheAssessorThatTheLockIsLost() throws Exception {
        cancelAssessment(HttpStatus.OK);

        verify(websocketMessagingService).sendMessageToUser(eq(TEST_PREFIX + "tutor1"), userTopic("/topic/assessment/lock-lost"),
                eq(new AssessmentLockLostDTO(modelingSubmission.getId(), modelingAssessment.getId())));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void cancelOwnAssessmentAsTutor_doesNotTellAnyoneThatTheLockIsLost() throws Exception {
        cancelAssessment(HttpStatus.OK);

        verify(websocketMessagingService, never()).sendMessageToUser(notNull(), userTopic("/topic/assessment/lock-lost"), isA(AssessmentLockLostDTO.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testOverrideAssessment_saveOfTheDraftOfAnotherTutorTellsTheTutorThatTheLockIsLost() throws Exception {
        overrideAssessment(TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", HttpStatus.OK, "false", false);

        verify(websocketMessagingService).sendMessageToUser(eq(TEST_PREFIX + "tutor1"), userTopic("/topic/assessment/lock-lost"), isA(AssessmentLockLostDTO.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testOverrideAssessment_saveOfTheOwnDraftDoesNotTellAnyoneThatTheLockIsLost() throws Exception {
        overrideAssessment(TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", HttpStatus.OK, "false", false);

        verify(websocketMessagingService, never()).sendMessageToUser(notNull(), userTopic("/topic/assessment/lock-lost"), isA(AssessmentLockLostDTO.class));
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
    void multipleCorrectionRoundsForExam() throws Exception {
        // Setup exam with 2 correction rounds and a programming exercise
        ExerciseGroup exerciseGroup1 = new ExerciseGroup();
        Exam exam = examUtilService.addExam(classExercise.getCourseViaExerciseGroupOrCourseMember());
        exam.setNumberOfCorrectionRoundsInExam(2);
        exam.addExerciseGroup(exerciseGroup1);
        exam.setVisibleDate(ZonedDateTime.now().minusHours(3));
        exam.setStartDate(ZonedDateTime.now().minusHours(2));
        exam.setEndDate(ZonedDateTime.now().minusHours(1));
        exam = examRepository.save(exam);

        Exam examWithExerciseGroups = examRepository.findWithExerciseGroupsAndExercisesById(exam.getId()).orElseThrow();
        exerciseGroup1 = examWithExerciseGroups.getExerciseGroups().getFirst();
        ModelingExercise exercise = ModelingExerciseFactory.generateModelingExerciseForExam(DiagramType.ClassDiagram, exerciseGroup1);
        exercise = exerciseRepository.save(exercise);
        exerciseGroup1.addExercise(exercise);

        // add student submission
        final var submission = modelingExerciseUtilService.addModelingSubmissionFromResources(exercise, "test-data/model-submission/model.54727.partial.json",
                TEST_PREFIX + "student1");

        Participation studentParticipation = submission.getParticipation();

        var testRunSubmission = modelingExerciseUtilService.addModelingSubmissionWithFinishedResultAndAssessor(exercise,
                ParticipationFactory.generateModelingSubmission("{}", true), TEST_PREFIX + "student2", TEST_PREFIX + "tutor1");
        var testRunParticipation = (StudentParticipation) testRunSubmission.getParticipation();
        testRunParticipation.setTestRun(true);
        studentParticipationRepository.save(testRunParticipation);
        var assessedParticipationId = studentParticipation.getId();

        // request to manually assess latest submission (correction round: 0)
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("lock", "true");
        params.add("correction-round", "0");
        queryInterceptor.startQueryCount();
        ModelingSubmissionResponseDTO submissionWithoutFirstAssessment = request.get("/api/modeling/exercises/" + exercise.getId() + "/modeling-submission-without-assessment",
                HttpStatus.OK, ModelingSubmissionResponseDTO.class, params);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from participation ") && sql.contains("correction_round") && sql.contains("count("))
                .hasSize(1).allSatisfy(sql -> assertThat(sql).doesNotContain("initialization_state", " join jhi_user "));
        // verify that no new submission was created
        assertThat(submissionWithoutFirstAssessment.id()).isEqualTo(submission.getId());
        // verify that the lock has been set
        ResultDTO firstLockedResult = resultsInCreationOrder(submissionWithoutFirstAssessment).getLast();
        assertThat(firstLockedResult.assessor().login()).isEqualTo(TEST_PREFIX + "tutor1");
        assertThat(firstLockedResult.assessmentType()).isEqualTo(AssessmentType.MANUAL);

        // make sure that new result correctly appears inside the continue box
        LinkedMultiValueMap<String, String> paramsGetAssessedCR1Tutor1 = new LinkedMultiValueMap<>();
        paramsGetAssessedCR1Tutor1.add("correction-round", "0");
        var assessedSubmissionList = request.getList("/api/modeling/exercises/" + exercise.getId() + "/modeling-submissions/assessed-by-me", HttpStatus.OK,
                ModelingSubmissionResponseDTO.class, paramsGetAssessedCR1Tutor1);

        assertThat(assessedSubmissionList).hasSize(1);
        assertThat(assessedSubmissionList.getFirst().id()).isEqualTo(submissionWithoutFirstAssessment.id());
        assertThat(resultOfCorrectionRound(assessedSubmissionList.getFirst(), 0)).map(ResultDTO::id).contains(firstLockedResult.id());

        // assess submission and submit
        List<Feedback> feedbacks = ParticipationFactory.generateFeedback().stream().peek(feedback -> feedback.setDetailText("Good work here")).toList();
        params = new LinkedMultiValueMap<>();
        params.add("submit", "true");
        ModelingAssessmentDTO body = new ModelingAssessmentDTO(toFeedbackDTOs(feedbacks), "text");
        final var firstSubmittedManualResult = request.putWithResponseBodyAndParams(API_MODELING_SUBMISSIONS + submissionWithoutFirstAssessment.id() + "/results/"
                + resultsInCreationOrder(submissionWithoutFirstAssessment).getFirst().id() + "/assessment", body, ResultDTO.class, HttpStatus.OK, params);

        // make sure that new result correctly appears after the assessment for first correction round
        assessedSubmissionList = request.getList("/api/modeling/exercises/" + exercise.getId() + "/modeling-submissions/assessed-by-me", HttpStatus.OK,
                ModelingSubmissionResponseDTO.class, paramsGetAssessedCR1Tutor1);

        assertThat(assessedSubmissionList).hasSize(1);
        assertThat(assessedSubmissionList.getFirst().id()).isEqualTo(submissionWithoutFirstAssessment.id());
        assertThat(resultOfCorrectionRound(assessedSubmissionList.getFirst(), 0)).isPresent();
        assertThat(firstSubmittedManualResult.assessor().login()).isEqualTo(TEST_PREFIX + "tutor1");

        // verify that the result contains the relationship
        assertThat(firstSubmittedManualResult).isNotNull();
        assertThat(firstSubmittedManualResult.submission().participation().id()).isEqualTo(studentParticipation.getId());

        // verify that the relationship between student participation,
        var databaseRelationshipStateOfResultsOverParticipation = studentParticipationRepository.findWithEagerSubmissionsAndResultsAssessorsById(studentParticipation.getId());
        assertThat(databaseRelationshipStateOfResultsOverParticipation).isPresent();
        var fetchedParticipation = databaseRelationshipStateOfResultsOverParticipation.get();

        assertThat(fetchedParticipation.getSubmissions()).hasSize(1);
        assertThat(fetchedParticipation.findLatestSubmission()).map(Submission::getId).contains(submissionWithoutFirstAssessment.id());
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

        final var submissionWithoutSecondAssessment = request.get("/api/modeling/exercises/" + exercise.getId() + "/modeling-submission-without-assessment", HttpStatus.OK,
                ModelingSubmissionResponseDTO.class, paramsSecondCorrection);

        // verify that the submission is not new
        assertThat(submissionWithoutSecondAssessment.id()).isEqualTo(submission.getId());
        // verify that the lock has been set
        ResultDTO secondLockedResult = resultsInCreationOrder(submissionWithoutSecondAssessment).getLast();
        assertThat(secondLockedResult.assessor().login()).isEqualTo(TEST_PREFIX + "tutor2");
        assertThat(secondLockedResult.assessmentType()).isEqualTo(AssessmentType.MANUAL);

        // verify that the relationship between student participation,
        databaseRelationshipStateOfResultsOverParticipation = studentParticipationRepository.findWithEagerSubmissionsAndResultsAssessorsById(studentParticipation.getId());
        assertThat(databaseRelationshipStateOfResultsOverParticipation).isPresent();
        fetchedParticipation = databaseRelationshipStateOfResultsOverParticipation.get();

        assertThat(fetchedParticipation.getSubmissions()).hasSize(1);
        assertThat(fetchedParticipation.findLatestSubmission()).map(Submission::getId).contains(submissionWithoutSecondAssessment.id());
        assertThat(participationUtilService.getResultsForParticipation(fetchedParticipation).stream().filter(result -> result.getCompletionDate() == null).findFirst())
                .map(Result::getId).contains(secondLockedResult.id());

        databaseRelationshipStateOfResultsOverSubmission = studentParticipationRepository.findAllWithEagerSubmissionsAndEagerResultsAndEagerAssessorByExerciseId(exercise.getId());
        assertThat(databaseRelationshipStateOfResultsOverSubmission).extracting(StudentParticipation::getId).containsExactlyInAnyOrder(assessedParticipationId,
                testRunParticipation.getId());
        fetchedParticipation = databaseRelationshipStateOfResultsOverSubmission.stream().filter(participation -> participation.getId().equals(assessedParticipationId)).findFirst()
                .orElseThrow();
        assertThat(fetchedParticipation.getSubmissions()).hasSize(1);
        assertThat(fetchedParticipation.findLatestSubmission()).isPresent();
        assertThat(fetchedParticipation.findLatestSubmission().orElseThrow().getResults()).hasSize(2);
        assertThat(fetchedParticipation.findLatestSubmission().orElseThrow().getLatestResult().getId()).isEqualTo(secondLockedResult.id());

        // assess submission and submit
        feedbacks = ParticipationFactory.generateFeedback().stream().peek(feedback -> feedback.setDetailText("Good work here")).toList();
        params = new LinkedMultiValueMap<>();
        params.add("submit", "true");
        body = new ModelingAssessmentDTO(toFeedbackDTOs(feedbacks), "text");
        final var secondSubmittedManualResult = request.putWithResponseBodyAndParams(API_MODELING_SUBMISSIONS + submissionWithoutFirstAssessment.id() + "/results/"
                + resultsInCreationOrder(submissionWithoutSecondAssessment).get(1).id() + "/assessment", body, ResultDTO.class, HttpStatus.OK, params);
        assertThat(secondSubmittedManualResult).isNotNull();

        // make sure that new result correctly appears after the assessment for second correction round
        LinkedMultiValueMap<String, String> paramsGetAssessedCR2 = new LinkedMultiValueMap<>();
        paramsGetAssessedCR2.add("correction-round", "1");
        assessedSubmissionList = request.getList("/api/modeling/exercises/" + exercise.getId() + "/modeling-submissions/assessed-by-me", HttpStatus.OK,
                ModelingSubmissionResponseDTO.class, paramsGetAssessedCR2);

        assertThat(assessedSubmissionList).hasSize(1);
        assertThat(assessedSubmissionList.getFirst().id()).isEqualTo(submissionWithoutSecondAssessment.id());
        assertThat(resultOfCorrectionRound(assessedSubmissionList.getFirst(), 1)).map(ResultDTO::id).contains(secondSubmittedManualResult.id());

        // make sure that they do not appear for the first correction round as the tutor only assessed the second correction round
        LinkedMultiValueMap<String, String> paramsGetAssessedCR1 = new LinkedMultiValueMap<>();
        paramsGetAssessedCR1.add("correction-round", "0");
        assessedSubmissionList = request.getList("/api/modeling/exercises/" + exercise.getId() + "/modeling-submissions/assessed-by-me", HttpStatus.OK,
                ModelingSubmissionResponseDTO.class, paramsGetAssessedCR1);

        assertThat(assessedSubmissionList).isEmpty();

        // Student should not have received a result over WebSocket as manual correction is ongoing
        verify(websocketMessagingService, never()).sendMessageToUser(notNull(), userTopic("/topic/newResults"),
                isA(de.tum.cit.aet.artemis.programming.dto.ResultResponseDTO.class));
    }

    private void assessmentDueDatePassed() {
        exerciseUtilService.updateAssessmentDueDate(classExercise.getId(), ZonedDateTime.now().minusSeconds(10));
    }

    private void overrideAssessment(String student, String originalAssessor, HttpStatus httpStatus, String submit, boolean originalAssessmentSubmitted) throws Exception {
        ModelingSubmission submission = ParticipationFactory.generateModelingSubmission(loadFileFromResources("test-data/model-submission/model.54727.json"), true);
        submission = modelingExerciseUtilService.addModelingSubmissionWithResultAndAssessor(classExercise, submission, student, originalAssessor);
        submission.getLatestResult().setCompletionDate(originalAssessmentSubmitted ? ZonedDateTime.now() : null);
        resultRepository.save(submission.getLatestResult());
        var params = new LinkedMultiValueMap<String, String>();
        params.add("submit", submit);
        List<Feedback> feedbacks = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54727.json");
        ModelingAssessmentDTO body = new ModelingAssessmentDTO(toFeedbackDTOs(feedbacks), "text");
        request.putWithResponseBodyAndParams(API_MODELING_SUBMISSIONS + submission.getId() + "/results/" + submission.getLatestResult().getId() + "/assessment", body,
                ResultDTO.class, httpStatus, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void overrideAssessment_inFirstCorrectionRoundByInstructor() throws Exception {
        String student = TEST_PREFIX + "student1";
        String originalAssessor = TEST_PREFIX + "tutor1";
        HttpStatus httpStatus = HttpStatus.OK;
        String submit = "true";

        ModelingSubmission submission = ParticipationFactory.generateModelingSubmission(loadFileFromResources("test-data/model-submission/model.54727.json"), true);
        submission = modelingExerciseUtilService.addModelingSubmissionWithResultAndAssessor(classExercise, submission, student, originalAssessor);

        Result newResult = participationUtilService
                .addResultToSubmission(submission, AssessmentType.MANUAL, userUtilService.getUserByLogin(TEST_PREFIX + "tutor2"), null, true, null).getLatestResult();

        resultRepository.save(submission.getLatestResult());
        var params = new LinkedMultiValueMap<String, String>();
        params.add("submit", submit);
        List<Feedback> feedbacks = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54727.json");
        ModelingAssessmentDTO body = new ModelingAssessmentDTO(toFeedbackDTOs(feedbacks), "text");
        request.putWithResponseBodyAndParams(API_MODELING_SUBMISSIONS + submission.getId() + "/results/" + newResult.getId() + "/assessment", body, ResultDTO.class, httpStatus,
                params);
    }

    private void createAssessment(ModelingSubmission submission, List<Feedback> feedbacks, String urlEnding, HttpStatus expectedStatus) throws Exception {
        // id 0 so no result exists and a new one will be created
        request.put(API_MODELING_SUBMISSIONS + submission.getId() + "/results/" + 0 + urlEnding, new ModelingAssessmentDTO(toFeedbackDTOs(feedbacks), "text"), expectedStatus);
    }

    /**
     * Maps a list of {@link Feedback} entities (as loaded in tests) into {@link FeedbackDTO}s so requests are built the way
     * the client sends them (a superset of the DTO fields is fine; Jackson maps only the DTO fields).
     *
     * @param feedbacks the feedback entities
     * @return the mapped DTOs
     */
    private List<FeedbackDTO> toFeedbackDTOs(List<Feedback> feedbacks) {
        return feedbacks.stream().map(FeedbackDTO::of).toList();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void overrideAssessmentAfterComplaint() throws Exception {
        ModelingExercise modelingExercise = ModelingExerciseFactory.generateModelingExercise(ZonedDateTime.now().minusDays(5), ZonedDateTime.now().plusDays(5),
                ZonedDateTime.now().plusDays(8), DiagramType.ClassDiagram, course);
        modelingExercise.setMaxPoints(10.0);
        modelingExercise.setBonusPoints(0.0);
        modelingExercise = exerciseRepository.saveAndFlush(modelingExercise);

        // creating participation of student1 by starting the exercise
        User student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElse(null);
        StudentParticipation studentParticipation = participationService.startExercise(modelingExercise, student1, false);

        // creating submission of student1
        ModelingSubmission submission = new ModelingSubmission();
        submission.setType(SubmissionType.MANUAL);
        submission.setParticipation(studentParticipation);
        submission.setSubmitted(Boolean.TRUE);
        submission.setSubmissionDate(ZonedDateTime.now());
        submission = submissionRepository.saveAndFlush(submission);

        // creating assessment by tutor1
        User tutor1 = userTestRepository.findOneByLogin("tutor1").orElse(null);
        Result firstResult = ParticipationFactory.generateResult(true, 50);
        firstResult.setAssessor(tutor1);
        firstResult.setHasComplaint(true);
        firstResult.setSubmission(submission);
        firstResult.setExerciseId(modelingExercise.getId());
        firstResult = resultRepository.saveAndFlush(firstResult);

        submission.addResult(firstResult);
        submission = submissionRepository.saveAndFlush(submission);

        // creating complaint by student 1
        Complaint complaint = new Complaint();
        complaint.setComplaintType(ComplaintType.COMPLAINT);
        complaint.setComplaintText("Unfair");
        complaint.setResult(firstResult);
        complaint.setAccepted(null);
        complaint.setSubmittedTime(null);
        complaint.setParticipant(student1);
        complaint = complaintRepository.saveAndFlush(complaint);

        // creating complaintResponse
        ComplaintResponse complaintResponse = new ComplaintResponse();
        complaintResponse.setComplaint(complaint);
        complaintResponse.getComplaint().setAccepted(true);
        complaintResponseRepository.saveAndFlush(complaintResponse);

        // could throw exception
        List<Feedback> feedbacks = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54727.json");  // 1,5/10 points
        final var assessmentUpdate = new AssessmentUpdate(feedbacks, complaintResponse, null);
        Result resultAfterComplaint = assessmentService.updateAssessmentAfterComplaint(submission.getLatestResult(), modelingExercise, assessmentUpdate);

        List<Feedback> overrideFeedback = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54745.json"); // 4/10 points
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("submit", "true");
        ModelingAssessmentDTO body = new ModelingAssessmentDTO(toFeedbackDTOs(overrideFeedback), "text");
        ResultDTO overwrittenResult = request.putWithResponseBodyAndParams(
                API_MODELING_SUBMISSIONS + submission.getId() + "/results/" + submission.getLatestResult().getId() + "/assessment", body, ResultDTO.class, HttpStatus.OK, params);

        assertThat(firstResult.getScore()).isEqualTo(50L); // first result was instantiated with a score of 50%
        assertThat(resultAfterComplaint.getScore()).isEqualTo(15L); // score after complaint evaluation got changed to 15%
        assertThat(overwrittenResult.score()).isEqualTo(40L); // the instructor overwrote the score to 40%
        assertThat(overwrittenResult.hasComplaint()).isFalse();

        // Also check that it's correctly saved in the database
        ModelingSubmission savedSubmission = modelingSubmissionRepo.findWithEagerResultById(submission.getId()).orElse(null);
        assertThat(savedSubmission).isNotNull();
        assertThat(savedSubmission.getLatestResult().getScore()).isEqualTo(40L);
        assertThat(savedSubmission.getFirstResult().hasComplaint()).isTrue();
        assertThat(savedSubmission.getLatestResult().hasComplaint()).isFalse();

    }

    /**
     * HTTP-level test for the assessment-after-complaint endpoint (previously only exercised through the service). The request
     * body is built the way the client sends it: feedbacks as {@link FeedbackDTO}s and the complaint response as a
     * {@link ComplaintResponseRequestDTO}. Pins the wire contract that the response carries the updated feedback references.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void testUpdateModelingAssessmentAfterComplaint_overHttp() throws Exception {
        ModelingSubmission submission = ParticipationFactory.generateModelingSubmission(loadFileFromResources("test-data/model-submission/model.54727.json"), true);
        submission = modelingExerciseUtilService.addModelingSubmissionWithResultAndAssessor(classExercise, submission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        Result modelingAssessment = submission.getLatestResult();

        Complaint complaint = new Complaint().result(modelingAssessment).complaintText("This is not fair");
        complaint = complaintRepository.save(complaint);

        // create the empty complaint response lock held by the responding tutor
        ComplaintResponse complaintResponse = complaintUtilService.createInitialEmptyResponse(TEST_PREFIX + "tutor2", complaint);

        List<Feedback> feedbacks = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54727.json");
        // build the request body the way the client does: FeedbackDTOs + a ComplaintResponseRequestDTO carrying the decision
        ModelingAssessmentUpdateDTO body = new ModelingAssessmentUpdateDTO(toFeedbackDTOs(feedbacks),
                new ComplaintResponseRequestDTO(complaintResponse.getId(), "rejected", new ComplaintResponseRequestDTO.ComplaintRequestDTO(complaint.getId(), false)), null);

        queryInterceptor.startQueryCount();
        ResultDTO updatedResult = request.putWithResponseBody(API_MODELING_SUBMISSIONS + submission.getId() + "/assessment-after-complaint", body, ResultDTO.class, HttpStatus.OK);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from long_feedback_text ") || sql.contains(" from feedback ") && sql.contains(".id=?"));
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.startsWith("insert into result ")).hasSize(1);

        assertThat(updatedResult).as("updated result found").isNotNull();
        assertThat(updatedResult.id()).isNotNull();
        assertThat(updatedResult.feedbacks()).as("updated feedback is returned").hasSameSizeAs(feedbacks);
        // wire contract: at least the referenced feedback keeps its reference (Apollon element highlighting relies on it)
        assertThat(updatedResult.feedbacks()).as("feedback reference survives the DTO round-trip").anySatisfy(feedback -> assertThat(feedback.reference()).isNotNull());
        // the complaint is resolved -> the new result is not flagged as complained (hasComplaint is null/false)
        assertThat(updatedResult.hasComplaint()).isNotEqualTo(true);
    }

    /**
     * Wire-contract pin for the save endpoint: the response must carry the assessor id, the assessment note text and the
     * feedback references, all of which the modeling assessment editor reads.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSaveModelingAssessment_responseCarriesWireContractFields() throws Exception {
        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.54727.json",
                TEST_PREFIX + "student1");
        List<Feedback> feedbacks = participationUtilService.loadAssessmentFomResources("test-data/model-assessment/assessment.54727.json");

        ModelingAssessmentDTO body = new ModelingAssessmentDTO(toFeedbackDTOs(feedbacks), "my assessment note");
        ResultDTO result = request.putWithResponseBody(API_MODELING_SUBMISSIONS + submission.getId() + "/results/0/assessment", body, ResultDTO.class, HttpStatus.OK);

        assertThat(result.assessor()).as("assessor is carried on the wire").isNotNull();
        assertThat(result.assessor().id()).as("assessor id is carried on the wire").isNotNull();
        assertThat(result.assessmentNote()).as("assessment note is carried on the wire").isNotNull();
        assertThat(result.assessmentNote().note()).as("assessment note text is carried on the wire").isEqualTo("my assessment note");
        assertThat(result.feedbacks()).as("feedback reference is carried on the wire").anySatisfy(feedback -> assertThat(feedback.reference()).isNotNull());
    }

    /**
     * JPA obligation (orphanRemoval): re-saving an assessment with a feedback omitted must delete the orphaned feedback row.
     * The kept feedback keeps its id through the DTO round-trip; a fresh reload asserts the exact surviving feedback set.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSaveModelingAssessment_omittedFeedbackIsOrphanRemoved() throws Exception {
        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.54727.json",
                TEST_PREFIX + "student1");

        List<Feedback> twoFeedbacks = List.of(new Feedback().credits(1.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("first"),
                new Feedback().credits(2.0).type(FeedbackType.MANUAL_UNREFERENCED).detailText("second"));
        createAssessment(submission, twoFeedbacks, "/assessment", HttpStatus.OK);

        Result stored = resultRepository.findDistinctWithFeedbackBySubmissionId(submission.getId()).orElseThrow();
        assertThat(stored.getFeedbacks()).hasSize(2);
        Feedback keptFeedback = stored.getFeedbacks().stream().filter(feedback -> "first".equals(feedback.getDetailText())).findFirst().orElseThrow();
        Long keptFeedbackId = keptFeedback.getId();
        Long omittedFeedbackId = stored.getFeedbacks().stream().filter(feedback -> !feedback.getId().equals(keptFeedbackId)).findFirst().orElseThrow().getId();

        // re-save the same result with only the kept feedback (its id preserved) -> the omitted feedback must be orphan-removed
        ModelingAssessmentDTO body = new ModelingAssessmentDTO(List.of(FeedbackDTO.of(keptFeedback)), "text");
        request.put(API_MODELING_SUBMISSIONS + submission.getId() + "/results/" + stored.getId() + "/assessment", body, HttpStatus.OK);

        // fresh reload (the HTTP call committed in its own transaction) -> exact surviving feedback set
        Result reloaded = resultRepository.findDistinctWithFeedbackBySubmissionId(submission.getId()).orElseThrow();
        assertThat(reloaded.getFeedbacks()).extracting(Feedback::getId).containsExactly(keptFeedbackId);
        assertThat(feedbackRepository.findById(omittedFeedbackId)).as("orphaned feedback row is deleted").isEmpty();
    }

    /**
     * Performance guard: mapping preview-only long feedback DTOs must bulk-load both the stored previews and full texts.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSaveModelingAssessment_manyLongFeedbacks_hasBoundedQueryCount() throws Exception {
        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.54727.json",
                TEST_PREFIX + "student1");
        List<FeedbackDTO> longFeedbackDtos = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            String detailText = ("long feedback " + i + " ").repeat(Constants.FEEDBACK_DETAIL_TEXT_SOFT_MAX_LENGTH);
            longFeedbackDtos.add(new FeedbackDTO(null, null, detailText, false, null, 1.0, null, FeedbackType.MANUAL_UNREFERENCED, null, null, null, null));
        }
        ResultDTO stored = request.putWithResponseBody(API_MODELING_SUBMISSIONS + submission.getId() + "/results/0/assessment", new ModelingAssessmentDTO(longFeedbackDtos, "text"),
                ResultDTO.class, HttpStatus.OK);

        List<FeedbackDTO> previewDtos = stored.feedbacks();
        assertThat(previewDtos).allMatch(FeedbackDTO::hasLongFeedbackText);
        ModelingAssessmentDTO body = new ModelingAssessmentDTO(previewDtos, "text");

        // The shared persistence path still saves each feedback separately; this bound rules out the two extra per-item
        // preview/full-text lookups that used to add 24 more queries for this payload.
        assertThatDb(
                () -> request.putWithResponseBody(API_MODELING_SUBMISSIONS + submission.getId() + "/results/" + stored.id() + "/assessment", body, ResultDTO.class, HttpStatus.OK))
                .hasBeenCalledAtMostTimes(50);
    }

    /**
     * Performance guard: saving feedbacks that reference many distinct grading instructions must issue one batch lookup, not
     * one query per feedback item.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSaveModelingAssessment_manyStructuredFeedbacks_hasBoundedQueryCount() throws Exception {
        // Persist 5 grading instructions across 3 criteria on the exercise.
        Set<GradingCriterion> criteria = exerciseUtilService.addGradingInstructionsToExercise(classExercise);
        gradingCriterionRepository.saveAll(criteria);
        List<GradingInstruction> instructions = criteria.stream().flatMap(c -> c.getStructuredGradingInstructions().stream()).toList();
        assertThat(instructions).isNotEmpty();

        ModelingSubmission submission = modelingExerciseUtilService.addModelingSubmissionFromResources(classExercise, "test-data/model-submission/model.54727.json",
                TEST_PREFIX + "student2");

        // 12 feedbacks, each referencing a distinct instruction (cycling through the 5 available ones).
        List<FeedbackDTO> structuredFeedbackDtos = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            GradingInstruction instruction = instructions.get(i % instructions.size());
            GradingInstructionDTO gradingInstructionDto = GradingInstructionDTO.of(instruction);
            structuredFeedbackDtos
                    .add(new FeedbackDTO(null, null, "detail " + i, false, null, 1.0, null, FeedbackType.MANUAL_UNREFERENCED, null, gradingInstructionDto, null, null));
        }

        // One batch query for grading instructions; the count must not grow with the number of feedbacks.
        assertThatDb(() -> request.putWithResponseBody(API_MODELING_SUBMISSIONS + submission.getId() + "/results/0/assessment",
                new ModelingAssessmentDTO(structuredFeedbackDtos, "text"), ResultDTO.class, HttpStatus.OK)).hasBeenCalledAtMostTimes(41);
    }

    /**
     * JPA obligation (query-count guard): fetching an assessment by submission id must not fan out into an N+1 explosion when
     * the DTO factory walks result -> submission -> participation -> student/team and feedbacks/assessor/assessmentNote.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testGetAssessmentBySubmissionId_boundedQueryCount() throws Exception {
        saveModelingSubmissionAndAssessment(true);
        exerciseUtilService.updateAssessmentDueDate(classExercise.getId(), ZonedDateTime.now().minusHours(1));

        assertThatDb(() -> request.get(API_MODELING_SUBMISSIONS + modelingSubmission.getId() + "/result", HttpStatus.OK, ResultDTO.class)).hasBeenCalledAtMostTimes(15);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testDeleteResult() throws Exception {
        Course course = exerciseUtilService.addCourseWithOneExerciseAndSubmissions(TEST_PREFIX, "modeling", 1,
                Optional.of(loadFileFromResources("test-data/model-submission/model.54727.json")));
        Exercise exercise = exerciseRepository.findAllExercisesByCourseId(course.getId()).iterator().next();
        exerciseUtilService.addAssessmentToExercise(exercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        exerciseUtilService.addAssessmentToExercise(exercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor2"));

        var submissions = participationUtilService.getAllSubmissionsOfExercise(exercise);
        Submission submission = submissions.getFirst();
        assertThat(submission.getResults()).hasSize(2);
        Result firstResult = submission.getFirstResult();
        Result lastResult = submission.getLatestResult();
        request.delete("/api/modeling/participations/" + submission.getParticipation().getId() + "/modeling-submissions/" + submission.getId() + "/results/" + firstResult.getId(),
                HttpStatus.OK);
        submission = submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(submission.getId());
        assertThat(submission.getResults()).hasSize(1);
        assertThat(submission.getFirstResult()).isEqualTo(lastResult);
    }

    /**
     * The results of a submission in the order they were created. The submission's results are an unordered set, so a
     * test that cares about the order of creation has to say so; ids ascend with creation.
     */
    private static List<ResultDTO> resultsInCreationOrder(ModelingSubmissionResponseDTO submission) {
        return submission.results().stream().sorted(Comparator.comparing(ResultDTO::id)).toList();
    }

    private static Optional<ResultDTO> resultOfCorrectionRound(ModelingSubmissionResponseDTO submission, int correctionRound) {
        return submission.results().stream().filter(result -> result.correctionRound() == correctionRound).findFirst();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void ownerWithoutResultRequiresCurrentCourseMembership() throws Exception {
        var submission = modelingExerciseUtilService.addModelingSubmission(classExercise, ParticipationFactory.generateModelingSubmission(validModel, true),
                TEST_PREFIX + "student1");
        var url = API_MODELING_SUBMISSIONS + submission.getId() + "/result";
        assertThat(submission.getLatestResult()).isNull();
        request.get(url, HttpStatus.NOT_FOUND, ResultDTO.class);
        userUtilService.unenrollUserFromCourse(userUtilService.getUserByLogin(TEST_PREFIX + "student1"), course);
        request.get(url, HttpStatus.FORBIDDEN, ResultDTO.class);
        assertThat(submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(submission.getId()).getLatestResult()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void ownerResultRequiresOwnershipEvenForInstructor() throws Exception {
        saveModelingSubmissionAndAssessment(true);
        exerciseUtilService.updateAssessmentDueDate(classExercise.getId(), ZonedDateTime.now().minusHours(1));
        var url = API_MODELING_SUBMISSIONS + modelingSubmission.getId() + "/result";
        request.get(url, HttpStatus.FORBIDDEN, ResultDTO.class);
        request.get(url + "?resultId=" + modelingSubmission.getLatestResult().getId(), HttpStatus.FORBIDDEN, ResultDTO.class);
        assertThat(request.get(url + "/for-instructor", HttpStatus.OK, ResultDTO.class).assessor()).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void ownerResultAlwaysFiltersInstructorOwner() throws Exception {
        var submission = modelingExerciseUtilService.addModelingSubmissionWithFinishedResultAndAssessor(classExercise,
                ParticipationFactory.generateModelingSubmission(validModel, true), TEST_PREFIX + "instructor1", TEST_PREFIX + "tutor1");
        exerciseUtilService.updateAssessmentDueDate(classExercise.getId(), ZonedDateTime.now().minusHours(1));
        var url = API_MODELING_SUBMISSIONS + submission.getId() + "/result";
        assertThat(request.get(url, HttpStatus.OK, ResultDTO.class).assessor()).isNull();
        assertThat(request.get(url + "?resultId=" + submission.getLatestResult().getId(), HttpStatus.OK, ResultDTO.class).assessor()).isNull();
        assertThat(request.get(url + "/for-instructor", HttpStatus.OK, ResultDTO.class).assessor()).isNotNull();
    }

    @ParameterizedTest
    @EnumSource(CourseRole.class)
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void instructorResultReadsUseCurrentOwningCourseRole(CourseRole role) throws Exception {
        saveModelingSubmissionAndAssessment(true);
        exerciseUtilService.updateAssessmentDueDate(classExercise.getId(), ZonedDateTime.now().minusHours(1));
        var caller = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        userUtilService.unenrollUserFromCourse(caller, course);
        userUtilService.enrollUserInCourse(caller, course, role);
        var url = API_MODELING_SUBMISSIONS + modelingSubmission.getId() + "/result";
        for (var suffix : List.of("", "?resultId=" + modelingSubmission.getLatestResult().getId())) {
            request.get(url + "/for-instructor" + suffix, role == CourseRole.INSTRUCTOR ? HttpStatus.OK : HttpStatus.FORBIDDEN, ResultDTO.class);
            request.get(url + suffix, HttpStatus.FORBIDDEN, ResultDTO.class);
        }
        userUtilService.unenrollUserFromCourse(caller, course);
        userUtilService.enrollUserInCourse(caller, courseUtilService.addEnrolledEmptyCourse("foreignmodelresult"), CourseRole.INSTRUCTOR);
        request.get(url + "/for-instructor", HttpStatus.FORBIDDEN, ResultDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void instructorResultsRetainStrictEligibilityAndTestRunException() throws Exception {
        var submission = modelingExerciseUtilService.addModelingSubmissionWithFinishedResultAndAssessor(classExercise,
                ParticipationFactory.generateModelingSubmission(validModel, true), TEST_PREFIX + "instructor1", TEST_PREFIX + "tutor1");
        var url = API_MODELING_SUBMISSIONS + submission.getId() + "/result";
        exerciseUtilService.updateAssessmentDueDate(classExercise.getId(), ZonedDateTime.now().plusHours(1));
        request.get(url + "/for-instructor", HttpStatus.FORBIDDEN, ResultDTO.class);
        var result = resultRepository.findByIdElseThrow(submission.getLatestResult().getId());
        result.setCompletionDate(null);
        resultRepository.save(result);
        exerciseUtilService.updateAssessmentDueDate(classExercise.getId(), ZonedDateTime.now().minusHours(1));
        request.get(url + "/for-instructor", HttpStatus.FORBIDDEN, ResultDTO.class);
        var participation = studentParticipationRepository.findByIdElseThrow(submission.getParticipation().getId());
        participation.setTestRun(true);
        studentParticipationRepository.save(participation);
        for (var suffix : List.of("", "?resultId=" + result.getId())) {
            request.get(url + "/for-instructor" + suffix, HttpStatus.OK, ResultDTO.class);
            request.get(url + suffix, HttpStatus.FORBIDDEN, ResultDTO.class);
        }
    }

}
