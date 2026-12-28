package de.tum.cit.aet.artemis.assessment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.assessment.domain.ExampleParticipation;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.TutorParticipation;
import de.tum.cit.aet.artemis.assessment.dto.TutorParticipationDTO;
import de.tum.cit.aet.artemis.assessment.repository.GradingCriterionRepository;
import de.tum.cit.aet.artemis.assessment.repository.GradingInstructionRepository;
import de.tum.cit.aet.artemis.assessment.service.ExampleSubmissionService;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.assessment.service.TutorParticipationService;
import de.tum.cit.aet.artemis.assessment.test_repository.ExampleParticipationTestRepository;
import de.tum.cit.aet.artemis.assessment.test_repository.TutorParticipationTestRepository;
import de.tum.cit.aet.artemis.core.util.TestResourceUtils;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.service.SubmissionService;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.exercise.util.ExerciseFactory;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;
import de.tum.cit.aet.artemis.text.domain.TextBlock;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorParticipationStatus;

class TutorParticipationIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "tutorparticipationintegration";

    @Autowired
    private SubmissionService submissionService;

    @Autowired
    private ExampleSubmissionService exampleSubmissionService;

    @Autowired
    private ExampleParticipationTestRepository exampleParticipationRepository;

    @Autowired
    private TutorParticipationService tutorParticipationService;

    @Autowired
    private GradingInstructionRepository gradingInstructionRepository;

    @Autowired
    private TutorParticipationTestRepository tutorParticipationRepository;

    @Autowired
    private GradingCriterionRepository gradingCriterionRepository;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private ResultService resultService;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    private ModelingExercise modelingExercise;

    private TextExercise textExercise;

    private List<String> textBlockIds;

    private String path;

    @BeforeEach
    void initTestCase() throws Exception {
        userUtilService.addUsers(TEST_PREFIX, 0, 1, 0, 1);
        Course course = courseUtilService.addEnrolledCourseWithModelingAndTextExercise(TEST_PREFIX);
        for (Exercise exercise : course.getExercises()) {
            if (exercise instanceof ModelingExercise) {
                modelingExercise = (ModelingExercise) exercise;
            }
            if (exercise instanceof TextExercise) {
                textExercise = (TextExercise) exercise;
            }
        }

        for (Exercise exercise : new Exercise[] { textExercise, modelingExercise }) {
            exercise.setTitle("exercise name");
            exerciseRepository.save(exercise);
            path = "/api/assessment/exercises/" + exercise.getId() + "/assess-example-submission";
        }

        textBlockIds = new ArrayList<>();
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTutorParticipateInModelingExerciseWithExampleSubmission(boolean usedForTutorial) throws Exception {
        var tutorId = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1").getId();

        ExampleParticipation exampleSubmission = prepareModelingExampleSubmission(usedForTutorial);
        var tutorParticipationDTO = request.postWithResponseBody(path, ParticipationFactory.toExampleSubmissionRequest(exampleSubmission), TutorParticipationDTO.class,
                HttpStatus.OK);
        assertThat(tutorParticipationDTO.trainedExampleSubmissions()).as("Tutor participation has example submission").hasSize(1);
        assertThat(tutorParticipationDTO.tutorId()).as("Tutor participation belongs to correct tutor").isEqualTo(tutorId);
        assertThat(tutorParticipationDTO.exerciseId()).as("Tutor participation belongs to correct exercise").isEqualTo(modelingExercise.getId());
        assertThat(tutorParticipationDTO.status()).as("Tutor participation has correct status").isEqualTo(TutorParticipationStatus.TRAINED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testModelingAssessmentMatchesSameElementAcrossReferenceTypeVersions() throws Exception {
        ExampleParticipation exampleSubmission = prepareModelingExampleSubmission(true);
        var result = exampleSubmission.getSubmission().getLatestResult();
        var feedback = ParticipationFactory.createManualTextFeedback(1D, "Class:element-id");
        resultService.addFeedbackToResult(result, List.of(feedback), true);

        feedback.setReference("class:element-id");

        request.postWithResponseBody(path, ParticipationFactory.toExampleSubmissionRequest(exampleSubmission), TutorParticipationDTO.class, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testModelingAssessmentRejectsFeedbackOnDifferentElement() throws Exception {
        ExampleParticipation exampleSubmission = prepareModelingExampleSubmission(true);
        var result = exampleSubmission.getSubmission().getLatestResult();
        var feedback = ParticipationFactory.createManualTextFeedback(1D, "Class:expected-id");
        resultService.addFeedbackToResult(result, List.of(feedback), true);

        feedback.setReference("class:different-id");

        var response = request
                .performMvcRequest(post(path).contentType(MediaType.APPLICATION_JSON)
                        .content(request.getObjectMapper().writeValueAsString(ParticipationFactory.toExampleSubmissionRequest(exampleSubmission))))
                .andExpect(status().isBadRequest()).andReturn().getResponse();
        Map<String, Object> problem = request.getObjectMapper().readValue(response.getContentAsString(), Map.class);
        assertThat(problem).containsEntry("errorKey", "invalid_assessment").containsEntry("skipAlert", true);
        assertThat(problem.get("errors")).isEqualTo(List.of(Map.of("reference", "class:different-id", "type", "UNNECESSARY_FEEDBACK")));
    }

    /**
     * Tests the tutor training with example submission in Text exercises.
     * In case tutor has provided a feedback which was not provided by the instructor, response is BAD_REQUEST.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTutorParticipateInTextExerciseWithExampleSubmissionAddingUnnecessaryFeedbackBadRequest() throws Exception {
        ExampleParticipation exampleSubmission = prepareTextExampleSubmission(true);

        Submission submissionWithResults = submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(exampleSubmission.getSubmission().getId());
        submissionWithResults.getLatestResult().addFeedback(ParticipationFactory.createManualTextFeedback(1D, textBlockIds.get(1)));
        exampleSubmission.setSubmission(submissionWithResults);

        var path = "/api/assessment/exercises/" + textExercise.getId() + "/assess-example-submission";
        request.performMvcRequest(post(path).contentType(MediaType.APPLICATION_JSON)
                .content(request.getObjectMapper().writeValueAsBytes(ParticipationFactory.toExampleSubmissionRequest(exampleSubmission)))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].type").value("UNNECESSARY_FEEDBACK"));
    }

    /**
     * Tests when tutor provides unnecessary unreferenced feedback in text example assessment, bad request exception is thrown
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTutorParticipateInTextExerciseWithExampleSubmissionAddingUnnecessaryUnreferencedFeedbackBadRequest() throws Exception {
        ExampleParticipation exampleSubmission = prepareTextExampleSubmission(true);

        Submission submissionWithResults = submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(exampleSubmission.getSubmission().getId());
        submissionWithResults.getLatestResult().addFeedback(ParticipationFactory.createPositiveFeedback(FeedbackType.MANUAL_UNREFERENCED));
        exampleSubmission.setSubmission(submissionWithResults);

        var path = "/api/assessment/exercises/" + textExercise.getId() + "/assess-example-submission";
        request.performMvcRequest(post(path).contentType(MediaType.APPLICATION_JSON)
                .content(request.getObjectMapper().writeValueAsBytes(ParticipationFactory.toExampleSubmissionRequest(exampleSubmission)))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].type").value("UNNECESSARY_FEEDBACK"));
    }

    /**
     * Tests the tutor training with example submission in Modelling exercises.
     * In case tutor has provided a feedback which was not provided by the instructor, response is BAD_REQUEST.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTutorParticipateInModelingExerciseWithExampleSubmissionAddingUnnecessaryFeedbackBadRequest() throws Exception {
        ExampleParticipation exampleSubmission = prepareModelingExampleSubmission(true);

        // Tutor reviewed the instructions.
        var tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        var tutorParticipation = new TutorParticipation().tutor(tutor).status(TutorParticipationStatus.REVIEWED_INSTRUCTIONS);
        tutorParticipationService.createNewParticipation(textExercise, tutor);
        exampleSubmission.addTutorParticipations(tutorParticipation);
        exampleSubmissionService.save(exampleSubmission);

        exampleSubmission.getSubmission().getLatestResult().addFeedback(ParticipationFactory.createManualTextFeedback(1D, "6aba5764-d102-4740-9675-b2bd0a4f2680"));
        var path = "/api/assessment/exercises/" + textExercise.getId() + "/assess-example-submission";
        request.post(path, ParticipationFactory.toExampleSubmissionRequest(exampleSubmission), HttpStatus.BAD_REQUEST);
    }

    /**
     * Tests when tutor provides unnecessry unreferenced feedback in modeling example assessment, bad request exception is thrown
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTutorParticipateInModelingExerciseWithExampleSubmissionAddingUnnecessaryUnreferencedFeedbackBadRequest() throws Exception {
        ExampleParticipation exampleSubmission = prepareModelingExampleSubmission(true);

        // Tutor reviewed the instructions.
        var tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        var tutorParticipation = new TutorParticipation().tutor(tutor).status(TutorParticipationStatus.REVIEWED_INSTRUCTIONS);
        tutorParticipationService.createNewParticipation(textExercise, tutor);
        exampleSubmission.addTutorParticipations(tutorParticipation);
        exampleSubmissionService.save(exampleSubmission);

        exampleSubmission.getSubmission().getLatestResult().addFeedback(ParticipationFactory.createPositiveFeedback(FeedbackType.MANUAL_UNREFERENCED));
        var path = "/api/assessment/exercises/" + textExercise.getId() + "/assess-example-submission";
        request.post(path, ParticipationFactory.toExampleSubmissionRequest(exampleSubmission), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void resettingAnExerciseDeletesOnlyItsTutorParticipations() throws Exception {
        ExampleParticipation exampleSubmission = prepareTextExampleSubmission(true);
        String assessExample = "/api/assessment/exercises/" + textExercise.getId() + "/assess-example-submission";
        var trained = request.postWithResponseBody(assessExample, ParticipationFactory.toExampleSubmissionRequest(exampleSubmission), TutorParticipationDTO.class, HttpStatus.OK);
        assertThat(trained.trainedExampleSubmissions()).as("The tutor trained with the example submission").hasSize(1);
        request.post("/api/assessment/exercises/" + modelingExercise.getId() + "/tutor-participations", null, HttpStatus.CREATED);

        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        request.delete("/api/exercise/exercises/" + textExercise.getId() + "/reset", HttpStatus.OK);

        assertThat(tutorParticipationRepository.findByAssessedExercise(textExercise)).as("Tutors start again after the reset").isEmpty();
        assertThat(exampleParticipationRepository.existsById(exampleSubmission.getId())).as("The example submissions belong to the exercise and stay").isTrue();
        assertThat(tutorParticipationRepository.findByAssessedExercise(modelingExercise)).as("Other exercises are not affected").hasSize(1);
    }

    @NonNull
    private ExampleParticipation prepareTextExampleSubmission(boolean usedForTutorial) throws Exception {
        var exampleSubmissionText = "This is first sentence:This is second sentence.";
        ExampleParticipation exampleSubmission = participationUtilService.generateExampleSubmission(exampleSubmissionText, textExercise, false, usedForTutorial);
        exampleSubmission = exampleSubmissionService.save(exampleSubmission);
        TextSubmission textSubmission = (TextSubmission) exampleSubmission.getSubmission();

        for (var sentence : exampleSubmissionText.split(":")) {
            var startIndex = exampleSubmissionText.indexOf(sentence);

            var textBlock = new TextBlock().text(sentence).startIndex(startIndex).endIndex(startIndex + sentence.length()).submission(textSubmission).manual();
            textBlock.computeId();

            // Store the id in textBlockIds for later access.
            textBlockIds.add(textBlock.getId());
        }

        if (usedForTutorial) {
            var result = submissionService.saveNewEmptyResult(exampleSubmission.getSubmission(), textExercise.getId());
            result.setExampleResult(true);
            result.setExerciseId(textExercise.getId());

            var feedback = ParticipationFactory.createManualTextFeedback(1D, textBlockIds.getFirst());
            var gradingCriterion = ExerciseFactory.generateGradingCriterion("criterion");
            // A grading criterion belongs to the exercise it grades, which the database now requires.
            gradingCriterion.setExercise(textExercise);
            gradingCriterion = gradingCriterionRepository.save(gradingCriterion);

            var instructions = ExerciseFactory.generateGradingInstructions(gradingCriterion, 1, 1);
            instructions = new HashSet<>(gradingInstructionRepository.saveAll(instructions));
            instructions.forEach(feedback::setGradingInstruction);
            resultService.addFeedbackToResult(result, List.of(feedback), true);
        }

        request.post("/api/assessment/exercises/" + textExercise.getId() + "/tutor-participations", null, HttpStatus.CREATED);
        return exampleSubmission;
    }

    @NonNull
    private ExampleParticipation prepareModelingExampleSubmission(boolean usedForTutorial) throws Exception {
        String validModel = TestResourceUtils.loadFileFromResources("test-data/model-submission/model.54727.json");
        ExampleParticipation exampleSubmission = participationUtilService.generateExampleSubmission(validModel, modelingExercise, false, usedForTutorial);
        exampleSubmissionService.save(exampleSubmission);
        if (usedForTutorial) {
            var result = submissionService.saveNewEmptyResult(exampleSubmission.getSubmission(), modelingExercise.getId());
            result.setExampleResult(true);
            resultRepository.save(result);
        }
        request.post("/api/assessment/exercises/" + modelingExercise.getId() + "/tutor-participations", null, HttpStatus.CREATED);
        return exampleSubmission;
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = { "INCORRECT_SCORE", "MISSING_GRADING_INSTRUCTION", "INCORRECT_GRADING_INSTRUCTION", "EMPTY_NEGATIVE_FEEDBACK" })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void tutorialFeedbackRejectsIncorrectAssessmentWithoutTrainingTutor(String error) throws Exception {
        var example = prepareTextExampleSubmission(true);
        var submission = submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(example.getSubmission().getId());
        example.setSubmission(submission);
        var result = submission.getLatestResult();
        var feedback = result.getFeedbacks().iterator().next();
        if (error.equals("EMPTY_NEGATIVE_FEEDBACK")) {
            feedback.setCredits(-1.0);
            feedback.setText("Instructor explanation");
            resultRepository.saveAndFlush(result);
        }
        switch (error) {
            case "INCORRECT_SCORE" -> feedback.setCredits(2.0);
            case "MISSING_GRADING_INSTRUCTION" -> feedback.setGradingInstruction(null);
            case "INCORRECT_GRADING_INSTRUCTION" -> {
                var criterion = ExerciseFactory.generateGradingCriterion("Different criterion");
                criterion.setExercise(textExercise);
                criterion = gradingCriterionRepository.save(criterion);
                var instruction = ExerciseFactory.generateGradingInstructions(criterion, 1, 1).iterator().next();
                feedback.setGradingInstruction(gradingInstructionRepository.save(instruction));
            }
            case "EMPTY_NEGATIVE_FEEDBACK" -> {
                feedback.setText("");
            }
            default -> throw new IllegalArgumentException(error);
        }
        var response = request
                .performMvcRequest(post("/api/assessment/exercises/{id}/assess-example-submission", textExercise.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content(request.getObjectMapper().writeValueAsBytes(ParticipationFactory.toExampleSubmissionRequest(example))))
                .andExpect(status().isBadRequest()).andReturn().getResponse();
        Map<String, Object> problem = request.getObjectMapper().readValue(response.getContentAsString(), Map.class);
        assertThat(problem).containsEntry("errorKey", "invalid_assessment");
        assertThat(problem.get("errors")).isEqualTo(List.of(Map.of("reference", feedback.getReference(), "type", error)));
        var tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        var persisted = tutorParticipationRepository.findWithEagerExampleSubmissionAndResultsByAssessedExerciseAndTutor(textExercise, tutor);
        assertThat(persisted.getStatus()).isEqualTo(TutorParticipationStatus.REVIEWED_INSTRUCTIONS);
        assertThat(persisted.getTrainedExampleParticipations()).isEmpty();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void unreferencedTutorialFeedbackMatchesOnceAndReportsWrongScore(boolean correct) throws Exception {
        var example = prepareTextExampleSubmission(true);
        var submission = submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(example.getSubmission().getId());
        example.setSubmission(submission);
        var result = submission.getLatestResult();
        var feedback = result.getFeedbacks().iterator().next();
        feedback.setType(FeedbackType.MANUAL_UNREFERENCED);
        feedback.setReference(null);
        resultRepository.saveAndFlush(result);
        if (!correct) {
            feedback.setCredits(2.0);
        }
        var url = "/api/assessment/exercises/" + textExercise.getId() + "/assess-example-submission";
        if (correct) {
            var response = request.postWithResponseBody(url, ParticipationFactory.toExampleSubmissionRequest(example), TutorParticipationDTO.class, HttpStatus.OK);
            assertThat(response.status()).isEqualTo(TutorParticipationStatus.TRAINED);
            var again = request.postWithResponseBody(url, ParticipationFactory.toExampleSubmissionRequest(example), TutorParticipationDTO.class, HttpStatus.OK);
            assertThat(again.id()).isEqualTo(response.id());
            var tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
            var persisted = tutorParticipationRepository.findWithEagerExampleSubmissionAndResultsByAssessedExerciseAndTutor(textExercise, tutor);
            assertThat(persisted.getTrainedExampleParticipations()).extracting(ExampleParticipation::getId).containsExactly(example.getId());
        }
        else {
            request.performMvcRequest(post(url).contentType(MediaType.APPLICATION_JSON)
                    .content(request.getObjectMapper().writeValueAsBytes(ParticipationFactory.toExampleSubmissionRequest(example)))).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorKey").value("invalid_assessment")).andExpect(jsonPath("$.errors[0].type").value("INCORRECT_SCORE"));
        }
    }

}
