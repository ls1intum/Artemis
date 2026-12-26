package de.tum.cit.aet.artemis.assessment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.domain.GradingInstruction;
import de.tum.cit.aet.artemis.assessment.repository.FeedbackRepository;
import de.tum.cit.aet.artemis.assessment.repository.GradingCriterionRepository;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.util.RequestUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.dto.UpdateFileUploadExerciseDTO;
import de.tum.cit.aet.artemis.fileupload.util.FileUploadExerciseUtilService;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.dto.UpdateModelingExerciseDTO;
import de.tum.cit.aet.artemis.modeling.util.ModelingExerciseUtilService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.dto.UpdateProgrammingExerciseDTO;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationLocalCILocalVCBatchTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

/** Updating the grading criteria of an exercise must not reach the criteria, instructions and feedback of another exercise. */
class GradingCriteriaUpdateIntegrationTest extends AbstractSpringIntegrationLocalCILocalVCBatchTest {

    private static final String TEST_PREFIX = "gradingcriteriaupdate";

    @Autowired
    private RequestUtilService request;

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private ExerciseUtilService exerciseUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private ModelingExerciseUtilService modelingExerciseUtilService;

    @Autowired
    private FileUploadExerciseUtilService fileUploadExerciseUtilService;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private GradingCriterionRepository gradingCriterionRepository;

    @Autowired
    private FeedbackRepository feedbackRepository;

    private Exercise otherExercise;

    private Feedback otherFeedback;

    @BeforeEach
    void createAssessedExerciseInAnotherCourse() {
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 1, 0);
        otherExercise = textExerciseUtilService.addCourseWithOneReleasedTextExercise().getExercises().iterator().next();
        gradingCriterionRepository.saveAll(exerciseUtilService.addGradingInstructionsToExercise(otherExercise));
        participationUtilService.addAssessmentWithFeedbackWithGradingInstructionsForExercise(otherExercise, TEST_PREFIX + "student1");
        otherFeedback = participationUtilService.getResultsForExercise(otherExercise).getFirst().getFeedbacks().iterator().next();
        otherFeedback.setCredits(otherFeedback.getGradingInstruction().getCredits());
        otherFeedback = feedbackRepository.save(otherFeedback);
    }

    @ParameterizedTest
    @CsvSource({ "FILE_UPLOAD, true", "FILE_UPLOAD, false", "TEXT, true", "TEXT, false", "MODELING, true", "MODELING, false", "PROGRAMMING, true", "PROGRAMMING, false" })
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void criteriaAndInstructionsOfAnotherExerciseAreRefusedAndUnchanged(ExerciseType type, boolean reEvaluate) throws Exception {
        request.get("/api/text/text-exercises/" + otherExercise.getId(), HttpStatus.FORBIDDEN, String.class);
        Exercise exercise = createExerciseOfEditor(type);
        long ownCriterionId = gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(exercise.getId()).iterator().next().getId();
        var otherCriteria = storedCriteria();
        long otherInstructionId = otherFeedback.getGradingInstruction().getId();
        long otherCriterionId = otherCriteria.getFirst().id();

        int statusForInstruction = update(exercise, criterion(ownCriterionId, otherInstructionId), reEvaluate);
        assertThat(feedbackRepository.findByIdElseThrow(otherFeedback.getId()).getCredits()).as("credits in the other exercise").isEqualTo(otherFeedback.getCredits());
        assertThat(storedCriteria()).isEqualTo(otherCriteria);
        assertThat(statusForInstruction).isEqualTo(HttpStatus.CONFLICT.value());

        int statusForCriterion = update(exercise, criterion(otherCriterionId, null), reEvaluate);
        assertThat(storedCriteria()).isEqualTo(otherCriteria);
        assertThat(statusForCriterion).isEqualTo(HttpStatus.CONFLICT.value());
    }

    private Exercise createExerciseOfEditor(ExerciseType type) {
        Course course = switch (type) {
            case TEXT -> textExerciseUtilService.addCourseWithOneReleasedTextExercise();
            case MODELING -> modelingExerciseUtilService.addCourseWithOneModelingExercise();
            case FILE_UPLOAD -> fileUploadExerciseUtilService.addCourseWithFourFileUploadExercise();
            case PROGRAMMING -> programmingExerciseUtilService.addCourseWithOneProgrammingExercise();
            default -> throw new IllegalArgumentException("No update with grading criteria for " + type);
        };
        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(TEST_PREFIX + "editor1"), course, CourseRole.EDITOR);
        Exercise exercise = type == ExerciseType.FILE_UPLOAD ? ExerciseUtilService.findFileUploadExerciseWithTitle(course.getExercises(), "released")
                : course.getExercises().iterator().next();
        gradingCriterionRepository.saveAll(exerciseUtilService.addGradingInstructionsToExercise(exercise));
        return exercise instanceof ProgrammingExercise ? programmingExerciseUtilService.findWithPlagiarismDetectionConfigAndGradingCriteriaById(exercise.getId()).orElseThrow()
                : exercise;
    }

    private static GradingCriterion criterion(Long criterionId, Long instructionId) {
        GradingInstruction instruction = new GradingInstruction();
        instruction.setId(instructionId);
        instruction.setCredits(5);
        GradingCriterion criterion = new GradingCriterion();
        criterion.setId(criterionId);
        criterion.setTitle("updated");
        criterion.addStructuredGradingInstruction(instruction);
        return criterion;
    }

    private int update(Exercise exercise, GradingCriterion criterion, boolean reEvaluate) throws Exception {
        exercise.setGradingCriteria(new LinkedHashSet<>(Set.of(criterion)));
        String url;
        Object body;
        switch (exercise) {
            case TextExercise textExercise -> {
                url = "/api/text/text-exercises";
                body = UpdateTextExerciseDTO.of(textExercise);
            }
            case ModelingExercise modelingExercise -> {
                url = "/api/modeling/modeling-exercises";
                body = UpdateModelingExerciseDTO.of(modelingExercise);
            }
            case FileUploadExercise fileUploadExercise -> {
                url = "/api/fileupload/file-upload-exercises" + (reEvaluate ? "" : "/" + exercise.getId());
                body = UpdateFileUploadExerciseDTO.of(fileUploadExercise);
            }
            case ProgrammingExercise programmingExercise -> {
                url = "/api/programming/programming-exercises";
                body = UpdateProgrammingExerciseDTO.of(programmingExercise, programmingExerciseUtilService.buildConfigOf(programmingExercise));
            }
            default -> throw new IllegalArgumentException("No update with grading criteria for " + exercise.getExerciseType());
        }
        if (reEvaluate) {
            url += "/" + exercise.getId() + "/re-evaluate?deleteFeedback=false";
        }
        return request.performMvcRequest(MockMvcRequestBuilders.put(url).contentType(MediaType.APPLICATION_JSON).content(request.getObjectMapper().writeValueAsString(body)))
                .andReturn().getResponse().getStatus();
    }

    private record StoredInstruction(long id, double credits) {
    }

    private record StoredCriterion(long id, String title, List<StoredInstruction> instructions) {
    }

    /** The criteria the other exercise owns, read from the database. */
    private List<StoredCriterion> storedCriteria() {
        return gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(otherExercise.getId()).stream()
                .map(criterion -> new StoredCriterion(criterion.getId(), criterion.getTitle(),
                        criterion.getStructuredGradingInstructions().stream().map(instruction -> new StoredInstruction(instruction.getId(), instruction.getCredits())).toList()))
                .toList();
    }
}
