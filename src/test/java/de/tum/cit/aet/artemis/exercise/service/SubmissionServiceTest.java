package de.tum.cit.aet.artemis.exercise.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.fail;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.ComplaintDTO;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;
import de.tum.cit.aet.artemis.assessment.test_repository.ComplaintTestRepository;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.assessment.util.ComplaintUtilService;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.util.CourseUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionResponseDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithComplaintDTO;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.modeling.service.ModelingSubmissionService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

class SubmissionServiceTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "submissionservicetest"; // only lower case is supported

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private ResultTestRepository resultRepository;

    @Autowired
    private SubmissionService submissionService;

    @Autowired
    private ModelingSubmissionService modelingSubmissionService;

    @Autowired
    private UserTestRepository userRepository;

    @Autowired
    private ComplaintTestRepository complaintRepository;

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private CourseUtilService courseUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private ComplaintUtilService complaintUtilService;

    private User student1;

    private User tutor1;

    private User tutor2;

    private Course examCourse;

    private TextExercise examTextExercise;

    private ModelingExercise examModelingExercise;

    private ProgrammingExercise examProgrammingExercise;

    private FileUploadExercise examFileUploadExercise;

    private Submission submission1;

    private Submission submission2;

    private Optional<Submission> unassessedSubmissionCorrectionRound0Tutor1;

    private Optional<Submission> unassessedSubmissionCorrectionRound1Tutor1;

    private Optional<Submission> unassessedSubmissionCorrectionRound0Tutor2;

    private Optional<Submission> unassessedSubmissionCorrectionRound1Tutor2;

    private List<Submission> submissionListTutor1CorrectionRound0;

    private List<Submission> submissionListTutor2CorrectionRound0;

    private List<Submission> submissionListTutor1CorrectionRound1;

    private List<Submission> submissionListTutor2CorrectionRound1;

    // set to true, if a tutor is only able to assess a submission if they have not assessed it any prior correction rounds
    private final boolean tutorAssessUnique = true;

    @BeforeEach
    void init() {
        userUtilService.addUsers(TEST_PREFIX, 3, 2, 0, 1);
        student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        tutor1 = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        tutor2 = userUtilService.getUserByLogin(TEST_PREFIX + "tutor2");

        examCourse = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        Exam exam = examUtilService.addExam(examCourse);

        exam.setNumberOfCorrectionRoundsInExam(2);
        exam = examRepository.save(exam);

        exam = examUtilService.addExerciseGroupsAndExercisesToExam(exam, true);
        examTextExercise = (TextExercise) exam.getExerciseGroups().getFirst().getExercises().stream().filter(ex -> ex instanceof TextExercise).findAny().orElse(null);
        examModelingExercise = (ModelingExercise) exam.getExerciseGroups().get(3).getExercises().stream().filter(ex -> ex instanceof ModelingExercise).findAny().orElse(null);
        examProgrammingExercise = (ProgrammingExercise) exam.getExerciseGroups().get(6).getExercises().stream().filter(ex -> ex instanceof ProgrammingExercise).findAny()
                .orElse(null);
        examFileUploadExercise = (FileUploadExercise) exam.getExerciseGroups().get(2).getExercises().stream().filter(exy -> exy instanceof FileUploadExercise).findAny()
                .orElse(null);
    }

    @AfterEach
    void tearDown() {
        if (submissionListTutor1CorrectionRound0 != null) {
            submissionListTutor1CorrectionRound0.clear();
        }
        if (submissionListTutor2CorrectionRound0 != null) {
            submissionListTutor2CorrectionRound0.clear();
        }
        if (submissionListTutor1CorrectionRound1 != null) {
            submissionListTutor1CorrectionRound1.clear();
        }
        if (submissionListTutor2CorrectionRound1 != null) {
            submissionListTutor2CorrectionRound1.clear();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCheckSubmissionAllowanceGroupCheck() {
        // Remove student1 from the course so they have no enrollment — access should be denied
        userUtilService.unenrollUserFromCourse(student1, examCourse);
        assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> submissionService.checkSubmissionAllowanceElseThrow(examTextExercise, null, student1));
    }

    private void queryTestingBasics(Exercise exercise) {
        Exam exam = exercise.getExerciseGroup().getExam();

        exam.setNumberOfCorrectionRoundsInExam(2);

        examRepository.save(exam);

        if (submission1 != null && submission2 != null) {
            submission1.submitted(true);
            submission2.submitted(true);

            if (exercise instanceof ProgrammingExercise) {
                programmingExerciseUtilService.addProgrammingSubmission(examProgrammingExercise, (ProgrammingSubmission) submission1, TEST_PREFIX + "student1");
                programmingExerciseUtilService.addProgrammingSubmission(examProgrammingExercise, (ProgrammingSubmission) submission2, TEST_PREFIX + "student1");
            }
            else {
                participationUtilService.addSubmission(exercise, submission1, TEST_PREFIX + "student1");
                participationUtilService.addSubmission(exercise, submission2, TEST_PREFIX + "student2");
            }
        }
    }

    private void getTutorSpecificCallsTutor1(Exercise exercise) {
        userUtilService.changeUser(TEST_PREFIX + "tutor1");
        unassessedSubmissionCorrectionRound0Tutor1 = submissionService.getRandomAssessableSubmission(exercise, true, 0);
        unassessedSubmissionCorrectionRound1Tutor1 = submissionService.getRandomAssessableSubmission(exercise, true, 1);
        submissionListTutor1CorrectionRound0 = submissionService.getAllSubmissionsAssessedByTutorForCorrectionRoundAndExerciseIgnoreTestRuns(exercise.getId(), tutor1, true, 0);
        submissionListTutor1CorrectionRound1 = submissionService.getAllSubmissionsAssessedByTutorForCorrectionRoundAndExerciseIgnoreTestRuns(exercise.getId(), tutor1, true, 1);
    }

    private void getTutorSpecificCallsTutor2(Exercise exercise) {
        userUtilService.changeUser(TEST_PREFIX + "tutor2");
        unassessedSubmissionCorrectionRound0Tutor2 = submissionService.getRandomAssessableSubmission(exercise, true, 0);
        unassessedSubmissionCorrectionRound1Tutor2 = submissionService.getRandomAssessableSubmission(exercise, true, 1);
        submissionListTutor2CorrectionRound0 = submissionService.getAllSubmissionsAssessedByTutorForCorrectionRoundAndExerciseIgnoreTestRuns(exercise.getId(), tutor2, true, 0);
        submissionListTutor2CorrectionRound1 = submissionService.getAllSubmissionsAssessedByTutorForCorrectionRoundAndExerciseIgnoreTestRuns(exercise.getId(), tutor2, true, 1);
    }

    private void getQueryResults(Exercise exercise) {
        getTutorSpecificCallsTutor1(exercise);
        getTutorSpecificCallsTutor2(exercise);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testProgrammingExerciseGetRandomSubmissionEligibleForNewAssessmentNoAssessments() {
        submission1 = new ProgrammingSubmission();
        submission2 = new ProgrammingSubmission();

        // setup
        queryTestingBasics(this.examProgrammingExercise);

        getQueryResults(this.examProgrammingExercise);

        assertThat(examProgrammingExercise.getExerciseGroup().getExam().getNumberOfCorrectionRoundsInExam()).isEqualTo(2);

        assertThat(unassessedSubmissionCorrectionRound0Tutor1).isPresent();
        assertThat(unassessedSubmissionCorrectionRound0Tutor1.get()).isIn(submission1, submission2);
        assertThat(unassessedSubmissionCorrectionRound1Tutor1).isEmpty();

        assertThat(submissionListTutor1CorrectionRound0).isEmpty();
        assertThat(submissionListTutor2CorrectionRound0).isEmpty();
        assertThat(submissionListTutor1CorrectionRound1).isEmpty();
        assertThat(submissionListTutor2CorrectionRound1).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testFileUploadExerciseGetRandomSubmissionEligibleForNewAssessment() {
        submission1 = new FileUploadSubmission();
        submission2 = new FileUploadSubmission();
        // setup
        queryTestingBasics(this.examFileUploadExercise);

        getQueryResults(this.examFileUploadExercise);

        assertThat(examFileUploadExercise.getExerciseGroup().getExam().getNumberOfCorrectionRoundsInExam()).isEqualTo(2L);

        assertThat(unassessedSubmissionCorrectionRound0Tutor1).isPresent();
        assertThat(unassessedSubmissionCorrectionRound0Tutor1.get()).isIn(submission1, submission2);
        assertThat(unassessedSubmissionCorrectionRound1Tutor1).isEmpty();

        assertThat(submissionListTutor1CorrectionRound0).isEmpty();
        assertThat(submissionListTutor2CorrectionRound0).isEmpty();
        assertThat(submissionListTutor1CorrectionRound1).isEmpty();
        assertThat(submissionListTutor2CorrectionRound1).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testFileUploadExerciseGetRandomSubmissionEligibleForNewAssessmentWithoutSubmission() {
        // setup
        queryTestingBasics(this.examFileUploadExercise);

        getQueryResults(this.examFileUploadExercise);

        assertThat(examFileUploadExercise.getExerciseGroup().getExam().getNumberOfCorrectionRoundsInExam()).isEqualTo(2L);

        assertThat(unassessedSubmissionCorrectionRound0Tutor1).isEmpty();
        assertThat(unassessedSubmissionCorrectionRound1Tutor1).isEmpty();

        assertThat(submissionListTutor1CorrectionRound0).isEmpty();
        assertThat(submissionListTutor2CorrectionRound0).isEmpty();
        assertThat(submissionListTutor1CorrectionRound1).isEmpty();
        assertThat(submissionListTutor2CorrectionRound1).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTextExerciseGetRandomSubmissionEligibleForNewAssessmentNoAssessments() {
        submission1 = new TextSubmission();
        submission2 = new TextSubmission();
        // setup
        queryTestingBasics(this.examTextExercise);

        getQueryResults(this.examTextExercise);

        assertThat(examTextExercise.getExerciseGroup().getExam().getNumberOfCorrectionRoundsInExam()).isEqualTo(2L);

        assertThat(unassessedSubmissionCorrectionRound0Tutor1).isPresent();
        assertThat(unassessedSubmissionCorrectionRound0Tutor1.get()).isIn(submission1, submission2);
        assertThat(unassessedSubmissionCorrectionRound1Tutor1).isEmpty();

        assertThat(submissionListTutor1CorrectionRound0).isEmpty();
        assertThat(submissionListTutor2CorrectionRound0).isEmpty();
        assertThat(submissionListTutor1CorrectionRound1).isEmpty();
        assertThat(submissionListTutor2CorrectionRound1).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTextExerciseGetRandomSubmissionEligibleForNewAssessmentOneAssessmentsWithoutLock() {
        submission1 = new TextSubmission();
        submission2 = new TextSubmission();
        // setup
        queryTestingBasics(examTextExercise);

        participationUtilService.addResultToSubmission(submission1, AssessmentType.MANUAL, tutor1, 10D, true);

        // checks
        getQueryResults(examTextExercise);

        assertThat(examTextExercise.getExerciseGroup().getExam().getNumberOfCorrectionRoundsInExam()).isEqualTo(2L);

        assertThat(unassessedSubmissionCorrectionRound0Tutor1).contains(submission2);
        assertThat(unassessedSubmissionCorrectionRound0Tutor2).contains(submission2);

        if (tutorAssessUnique) {
            assertThat(unassessedSubmissionCorrectionRound1Tutor1).isEmpty();
        }
        else {
            assertThat(unassessedSubmissionCorrectionRound1Tutor1).contains(submission1);
        }
        assertThat(unassessedSubmissionCorrectionRound1Tutor2).contains(submission1);

        assertThat(submissionListTutor1CorrectionRound0).hasSize(1);
        assertThat(submissionListTutor1CorrectionRound0.getFirst()).isEqualTo(submission1);
        assertThat(submissionListTutor2CorrectionRound0).isEmpty();
        assertThat(submissionListTutor1CorrectionRound1).isEmpty();
        assertThat(submissionListTutor2CorrectionRound1).isEmpty();

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTextExerciseGetRandomSubmissionEligibleForNewAssessmentOneAssessmentsWithLock() {
        submission1 = new TextSubmission();
        submission2 = new TextSubmission();
        // setup
        queryTestingBasics(this.examTextExercise);

        Result resultWithLock;

        resultWithLock = submissionService.saveNewEmptyResult(submission1);
        resultWithLock.setAssessor(tutor1);
        resultWithLock.setAssessmentType(AssessmentType.MANUAL);
        resultWithLock.setExerciseId(examTextExercise.getId());
        resultRepository.save(resultWithLock);

        // checks
        getQueryResults(examTextExercise);

        assertThat(examTextExercise.getExerciseGroup().getExam().getNumberOfCorrectionRoundsInExam()).isEqualTo(2L);

        assertThat(unassessedSubmissionCorrectionRound0Tutor1).contains(submission2);
        assertThat(unassessedSubmissionCorrectionRound1Tutor1).isEmpty();

        assertThat(submissionListTutor1CorrectionRound0).hasSize(1);
        assertThat(submissionListTutor1CorrectionRound0.getFirst()).isEqualTo(submission1);
        assertThat(submissionListTutor2CorrectionRound0).isEmpty();
        assertThat(submissionListTutor1CorrectionRound1).isEmpty();
        assertThat(submissionListTutor2CorrectionRound1).isEmpty();

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTextExerciseGetRandomSubmissionEligibleForNewAssessmentOneAssessmentsInSecondCorrectionRoundWithoutLock() {
        submission1 = new TextSubmission();
        submission2 = new TextSubmission();
        // setup
        queryTestingBasics(this.examTextExercise);

        participationUtilService.addResultToSubmission(submission1, AssessmentType.MANUAL, tutor1, 10D, true);
        participationUtilService.addResultToSubmission(submission1, AssessmentType.MANUAL, tutor2, 20D, true);

        // checks
        getQueryResults(examTextExercise);

        assertThat(submission1.getResults()).hasSize(2);

        assertThat(examTextExercise.getExerciseGroup().getExam().getNumberOfCorrectionRoundsInExam()).isEqualTo(2);

        assertThat(unassessedSubmissionCorrectionRound0Tutor1).contains(submission2);
        assertThat(unassessedSubmissionCorrectionRound1Tutor1).isEmpty();

        assertThat(submissionListTutor1CorrectionRound0).hasSize(1);
        assertThat(submissionListTutor1CorrectionRound0.getFirst()).isEqualTo(submission1);
        assertThat(submissionListTutor2CorrectionRound0).isEmpty();
        assertThat(submissionListTutor1CorrectionRound1).isEmpty();
        assertThat(submissionListTutor2CorrectionRound1).hasSize(1);
        assertThat(submissionListTutor2CorrectionRound1.getFirst()).isEqualTo(submission1);

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTextExerciseGetRandomSubmissionEligibleForNewAssessmentOneAssessmentsInSecondCorrectionRoundWithLock() {
        submission1 = new TextSubmission();
        submission2 = new TextSubmission();
        // setup
        queryTestingBasics(this.examTextExercise);

        participationUtilService.addResultToSubmission(submission1, AssessmentType.MANUAL, tutor1, 10D, true);

        Result resultForSecondCorrectionWithLock;

        resultForSecondCorrectionWithLock = submissionService.saveNewEmptyResult(submission1);
        resultForSecondCorrectionWithLock.setAssessor(tutor2);
        resultForSecondCorrectionWithLock.setAssessmentType(AssessmentType.MANUAL);
        resultForSecondCorrectionWithLock.setExerciseId(examTextExercise.getId());
        resultRepository.save(resultForSecondCorrectionWithLock);

        // checks
        getQueryResults(examTextExercise);

        assertThat(submission1.getResults()).hasSize(2);

        assertThat(examTextExercise.getExerciseGroup().getExam().getNumberOfCorrectionRoundsInExam()).isEqualTo(2);

        assertThat(unassessedSubmissionCorrectionRound0Tutor1).contains(submission2);
        assertThat(unassessedSubmissionCorrectionRound1Tutor1).isEmpty();

        assertThat(submissionListTutor1CorrectionRound0).hasSize(1);
        assertThat(submissionListTutor1CorrectionRound0.getFirst()).isEqualTo(submission1);
        assertThat(submissionListTutor2CorrectionRound0).isEmpty();
        assertThat(submissionListTutor1CorrectionRound1).isEmpty();
        assertThat(submissionListTutor2CorrectionRound1).hasSize(1);
        assertThat(submissionListTutor2CorrectionRound1.getFirst()).isEqualTo(submission1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void modelingAssessmentReadsDoNotGrowWithEligibleStudents() {
        var first = participationUtilService.addSubmission(examModelingExercise, new ModelingSubmission().submitted(true), TEST_PREFIX + "student1");
        queryInterceptor.startQueryCount();
        assertThat(modelingSubmissionService.findRandomSubmissionWithoutExistingAssessment(false, 0, examModelingExercise, true)).contains((ModelingSubmission) first);
        long single = queryInterceptor.getQueryCount();

        participationUtilService.addSubmission(examModelingExercise, new ModelingSubmission().submitted(true), TEST_PREFIX + "student2");
        participationUtilService.addSubmission(examModelingExercise, new ModelingSubmission().submitted(true), TEST_PREFIX + "student3");
        queryInterceptor.startQueryCount();
        assertThat(modelingSubmissionService.findRandomSubmissionWithoutExistingAssessment(false, 0, examModelingExercise, true)).isPresent();
        assertThat(queryInterceptor.getQueryCount()).isEqualTo(single);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testModelingExerciseGetRandomSubmissionEligibleForNewAssessmentNoAssessments() {
        submission1 = new ModelingSubmission();
        submission2 = new ModelingSubmission();
        // setup
        queryTestingBasics(this.examModelingExercise);

        // checks
        getQueryResults(examModelingExercise);

        assertThat(examModelingExercise.getExerciseGroup().getExam().getNumberOfCorrectionRoundsInExam()).isEqualTo(2L);

        assertThat(unassessedSubmissionCorrectionRound0Tutor1).isPresent();
        assertThat(unassessedSubmissionCorrectionRound0Tutor1.get()).isIn(submission1, submission2);
        assertThat(unassessedSubmissionCorrectionRound1Tutor1).isEmpty();

        assertThat(submissionListTutor1CorrectionRound0).isEmpty();
        assertThat(submissionListTutor2CorrectionRound0).isEmpty();
        assertThat(submissionListTutor1CorrectionRound1).isEmpty();
        assertThat(submissionListTutor2CorrectionRound1).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testModelingExerciseGetRandomSubmissionEligibleForNewAssessmentOneAssessmentsWithoutLock() {
        submission1 = new ModelingSubmission();
        submission2 = new ModelingSubmission();
        // setup
        queryTestingBasics(this.examModelingExercise);

        participationUtilService.addResultToSubmission(submission1, AssessmentType.MANUAL, tutor1, 10D, true);

        // checks
        getQueryResults(examModelingExercise);

        assertThat(examModelingExercise.getExerciseGroup().getExam().getNumberOfCorrectionRoundsInExam()).isEqualTo(2);

        assertThat(unassessedSubmissionCorrectionRound0Tutor1).contains(submission2);

        if (tutorAssessUnique) {
            assertThat(unassessedSubmissionCorrectionRound1Tutor1).isEmpty();
        }
        else {
            assertThat(unassessedSubmissionCorrectionRound1Tutor1).contains(submission1);
        }

        assertThat(unassessedSubmissionCorrectionRound1Tutor2).contains(submission1);

        assertThat(submissionListTutor1CorrectionRound0).hasSize(1);
        assertThat(submissionListTutor1CorrectionRound0.getFirst()).isEqualTo(submission1);

        assertThat(submissionListTutor2CorrectionRound0).isEmpty();
        assertThat(submissionListTutor1CorrectionRound1).isEmpty();
        assertThat(submissionListTutor2CorrectionRound1).isEmpty();

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testModelingExerciseGetRandomSubmissionEligibleForNewAssessmentOneAssessmentsWithLock() {
        submission1 = new ModelingSubmission();
        submission2 = new ModelingSubmission();
        // setup
        queryTestingBasics(this.examModelingExercise);

        Result resultWithLock;

        resultWithLock = submissionService.saveNewEmptyResult(submission1);
        resultWithLock.setAssessor(tutor1);
        resultWithLock.setAssessmentType(AssessmentType.MANUAL);
        resultWithLock.setExerciseId(examModelingExercise.getId());
        resultRepository.save(resultWithLock);

        // checks
        getQueryResults(examModelingExercise);

        assertThat(examModelingExercise.getExerciseGroup().getExam().getNumberOfCorrectionRoundsInExam()).isEqualTo(2L);

        assertThat(unassessedSubmissionCorrectionRound0Tutor1).contains(submission2);
        assertThat(unassessedSubmissionCorrectionRound1Tutor1).isEmpty();

        assertThat(submissionListTutor1CorrectionRound0).hasSize(1);
        assertThat(submissionListTutor1CorrectionRound0.getFirst()).isEqualTo(submission1);
        assertThat(submissionListTutor2CorrectionRound0).isEmpty();
        assertThat(submissionListTutor1CorrectionRound1).isEmpty();
        assertThat(submissionListTutor2CorrectionRound1).isEmpty();

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testModelingExerciseGetRandomSubmissionEligibleForNewAssessmentOneAssessmentsInSecondCorrectionRoundWithoutLock() {
        submission1 = new ModelingSubmission();
        submission2 = new ModelingSubmission();
        // setup
        queryTestingBasics(this.examModelingExercise);

        participationUtilService.addResultToSubmission(submission1, AssessmentType.MANUAL, tutor1, 10D, true);
        participationUtilService.addResultToSubmission(submission1, AssessmentType.MANUAL, tutor2, 20D, true);

        // checks
        getQueryResults(examModelingExercise);

        assertThat(submission1.getResults()).hasSize(2);

        assertThat(examModelingExercise.getExerciseGroup().getExam().getNumberOfCorrectionRoundsInExam()).isEqualTo(2);

        assertThat(unassessedSubmissionCorrectionRound0Tutor1).contains(submission2);
        assertThat(unassessedSubmissionCorrectionRound1Tutor1).isEmpty();

        assertThat(submissionListTutor1CorrectionRound0).hasSize(1);
        assertThat(submissionListTutor1CorrectionRound0.getFirst()).isEqualTo(submission1);
        assertThat(submissionListTutor2CorrectionRound0).isEmpty();
        assertThat(submissionListTutor1CorrectionRound1).isEmpty();
        assertThat(submissionListTutor2CorrectionRound1).hasSize(1);
        assertThat(submissionListTutor2CorrectionRound1.getFirst()).isEqualTo(submission1);

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testModelingExerciseGetRandomSubmissionEligibleForNewAssessmentOneAssessmentsInSecondCorrectionRoundWithLock() {
        submission1 = new ModelingSubmission();
        submission2 = new ModelingSubmission();
        // setup
        queryTestingBasics(this.examModelingExercise);

        participationUtilService.addResultToSubmission(submission1, AssessmentType.MANUAL, tutor1, 10D, true);

        Result resultForSecondCorrectionWithLock = submissionService.saveNewEmptyResult(submission1);
        resultForSecondCorrectionWithLock.setAssessor(tutor2);
        resultForSecondCorrectionWithLock.setAssessmentType(AssessmentType.MANUAL);
        resultForSecondCorrectionWithLock.setExerciseId(examModelingExercise.getId());
        resultRepository.save(resultForSecondCorrectionWithLock);

        // checks
        getQueryResults(examModelingExercise);

        assertThat(submission1.getResults()).hasSize(2);

        assertThat(examModelingExercise.getExerciseGroup().getExam().getNumberOfCorrectionRoundsInExam()).isEqualTo(2);

        assertThat(unassessedSubmissionCorrectionRound0Tutor1).contains(submission2);
        assertThat(unassessedSubmissionCorrectionRound1Tutor1).isEmpty();

        assertThat(submissionListTutor1CorrectionRound0).hasSize(1);
        assertThat(submissionListTutor1CorrectionRound0.getFirst()).isEqualTo(submission1);
        assertThat(submissionListTutor2CorrectionRound0).isEmpty();
        assertThat(submissionListTutor1CorrectionRound1).isEmpty();
        assertThat(submissionListTutor2CorrectionRound1).hasSize(1);
        assertThat(submissionListTutor2CorrectionRound1.getFirst()).isEqualTo(submission1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetSubmissionsWithComplaintsForExerciseAsInstructor() {
        var participation1 = participationUtilService.createAndSaveParticipationForExercise(examTextExercise, TEST_PREFIX + "student1");
        var participation2 = participationUtilService.createAndSaveParticipationForExercise(examTextExercise, TEST_PREFIX + "student2");
        var participation3 = participationUtilService.createAndSaveParticipationForExercise(examTextExercise, TEST_PREFIX + "student3");

        participationUtilService.addSubmissionWithFinishedResultsWithAssessor(participation1, new TextSubmission(), TEST_PREFIX + "tutor2");
        var submissionWithComplaintSameTutor = participationUtilService.addSubmissionWithFinishedResultsWithAssessor(participation2, new TextSubmission(),
                TEST_PREFIX + "instructor1");
        var submissionWithComplaintOtherTutor = participationUtilService.addSubmissionWithFinishedResultsWithAssessor(participation3, new TextSubmission(), TEST_PREFIX + "tutor2");
        complaintUtilService.addComplaintToSubmission(submissionWithComplaintSameTutor, TEST_PREFIX + "student2", ComplaintType.COMPLAINT);
        complaintUtilService.addComplaintToSubmission(submissionWithComplaintOtherTutor, TEST_PREFIX + "student3", ComplaintType.COMPLAINT);

        List<SubmissionWithComplaintDTO> dtoList = submissionService.getSubmissionsWithComplaintsForExercise(examTextExercise.getId(), true);

        List<Long> submissionIdsFromDTO = dtoList.stream().map(SubmissionWithComplaintDTO::submission).filter(Objects::nonNull).map(SubmissionResponseDTO::id).toList();
        List<ComplaintDTO> complaintsFromDTO = dtoList.stream().map(SubmissionWithComplaintDTO::complaint).filter(Objects::nonNull).toList();

        assertThat(dtoList).hasSize(2);
        assertThat(complaintsFromDTO).hasSize(2);
        assertThat(submissionIdsFromDTO).isEqualTo(List.of(submissionWithComplaintSameTutor.getId(), submissionWithComplaintOtherTutor.getId()));

        dtoList.forEach(dto -> {
            if (Objects.equals(dto.submission().id(), submissionWithComplaintSameTutor.getId())) {
                assertThat(complaintRepository.findByResultSubmissionId(dto.submission().id()).orElseThrow().getStudent().getLogin()).isEqualTo(TEST_PREFIX + "student2");
            }
            else if (Objects.equals(dto.submission().id(), submissionWithComplaintOtherTutor.getId())) {
                assertThat(complaintRepository.findByResultSubmissionId(dto.submission().id()).orElseThrow().getStudent().getLogin()).isEqualTo(TEST_PREFIX + "student3");
            }
            else {
                fail("Unreachable statement");
            }
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetSubmissionsWithComplaintsForExerciseAsTutor() {
        var participation1 = participationUtilService.createAndSaveParticipationForExercise(examTextExercise, TEST_PREFIX + "student1");
        var participation2 = participationUtilService.createAndSaveParticipationForExercise(examTextExercise, TEST_PREFIX + "student2");
        var participation3 = participationUtilService.createAndSaveParticipationForExercise(examTextExercise, TEST_PREFIX + "student3");

        participationUtilService.addSubmissionWithFinishedResultsWithAssessor(participation1, new TextSubmission(), TEST_PREFIX + "tutor2");
        var submissionWithComplaintSameTutor = participationUtilService.addSubmissionWithFinishedResultsWithAssessor(participation2, new TextSubmission(), TEST_PREFIX + "tutor1");
        var submissionWithComplaintOtherTutor = participationUtilService.addSubmissionWithFinishedResultsWithAssessor(participation3, new TextSubmission(), TEST_PREFIX + "tutor2");
        complaintUtilService.addComplaintToSubmission(submissionWithComplaintSameTutor, TEST_PREFIX + "student2", ComplaintType.COMPLAINT);
        complaintUtilService.addComplaintToSubmission(submissionWithComplaintOtherTutor, TEST_PREFIX + "student3", ComplaintType.COMPLAINT);

        List<SubmissionWithComplaintDTO> dtoList = submissionService.getSubmissionsWithComplaintsForExercise(examTextExercise.getId(), false);

        List<Long> submissionIdsFromDTO = dtoList.stream().map(SubmissionWithComplaintDTO::submission).filter(Objects::nonNull).map(SubmissionResponseDTO::id).toList();
        List<ComplaintDTO> complaintsFromDTO = dtoList.stream().map(SubmissionWithComplaintDTO::complaint).filter(Objects::nonNull).toList();

        assertThat(dtoList).hasSize(1);
        assertThat(complaintsFromDTO).hasSize(1);
        assertThat(submissionIdsFromDTO).isEqualTo(List.of(submissionWithComplaintOtherTutor.getId()));
        dtoList.forEach(dto -> {
            if (Objects.equals(dto.submission().id(), submissionWithComplaintOtherTutor.getId())) {
                assertThat(complaintRepository.findByResultSubmissionId(dto.submission().id()).orElseThrow().getStudent().getLogin()).isEqualTo(TEST_PREFIX + "student3");
            }
            else {
                fail("Unreachable statement");
            }
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetSubmissionsWithMoreFeedbackRequestsForExerciseAsTutor() {
        var participation1 = participationUtilService.createAndSaveParticipationForExercise(examTextExercise, TEST_PREFIX + "student1");
        var participation2 = participationUtilService.createAndSaveParticipationForExercise(examTextExercise, TEST_PREFIX + "student2");
        var participation3 = participationUtilService.createAndSaveParticipationForExercise(examTextExercise, TEST_PREFIX + "student3");

        participationUtilService.addSubmissionWithFinishedResultsWithAssessor(participation1, new TextSubmission(), TEST_PREFIX + "tutor2");
        var submissionWithRequestSameTutor = participationUtilService.addSubmissionWithFinishedResultsWithAssessor(participation2, new TextSubmission(), TEST_PREFIX + "tutor1");
        var submissionWithRequestOtherTutor = participationUtilService.addSubmissionWithFinishedResultsWithAssessor(participation3, new TextSubmission(), TEST_PREFIX + "tutor2");
        complaintUtilService.addComplaintToSubmission(submissionWithRequestSameTutor, TEST_PREFIX + "student2", ComplaintType.MORE_FEEDBACK);
        complaintUtilService.addComplaintToSubmission(submissionWithRequestOtherTutor, TEST_PREFIX + "student3", ComplaintType.MORE_FEEDBACK);

        var counts = assertThatDb(() -> complaintRepository.countForDashboard(Set.of(examTextExercise.getId()), false)).hasBeenCalledTimes(1);
        assertThat(counts).isEqualTo(new ComplaintRepository.DashboardCounts(0, 0, 2, 0));

        var dtoList = assertThatDb(() -> submissionService.getSubmissionsWithMoreFeedbackRequestsForExercise(examTextExercise.getId())).hasBeenCalledAtMostTimes(8);

        List<Long> submissionIdsFromDTO = dtoList.stream().map(SubmissionWithComplaintDTO::submission).filter(Objects::nonNull).map(SubmissionResponseDTO::id).toList();
        List<ComplaintDTO> requestsFromDTO = dtoList.stream().map(SubmissionWithComplaintDTO::complaint).filter(Objects::nonNull).toList();

        assertThat(dtoList).hasSize(1);
        assertThat(requestsFromDTO).hasSize(1);
        assertThat(submissionIdsFromDTO).isEqualTo(List.of(submissionWithRequestSameTutor.getId()));
        dtoList.forEach(dto -> {
            if (Objects.equals(dto.submission().id(), submissionWithRequestSameTutor.getId())) {
                assertThat(complaintRepository.findByResultSubmissionId(dto.submission().id()).orElseThrow().getStudent().getLogin()).isEqualTo(TEST_PREFIX + "student2");
            }
            else {
                fail("Unreachable statement");
            }
        });
    }

    @Test
    void testCopyFeedbackSetValues() {
        List<Feedback> oldFeedbacks = List.of(new Feedback().text("Feedback 1").credits(1.), // should get positive = true
                new Feedback().type(FeedbackType.AUTOMATIC).credits(0.).positive(true), // should stay positive
                new Feedback().detailText("test"), // no credits, should get credits = 0 and positive = true
                new Feedback().credits(-2.5) // should get positive = false
        );
        Result oldResult = new Result();
        oldResult.setExerciseId(examTextExercise.getId());
        oldResult.setFeedbacks(oldFeedbacks);

        // Copying the feedback saves the new result, so it needs the submission it belongs to.
        Submission submission = participationUtilService.addSubmission(examTextExercise, new TextSubmission(), TEST_PREFIX + "student1");
        Result newResult = new Result();
        newResult.setExerciseId(examTextExercise.getId());
        newResult.setSubmission(submission);

        Set<Feedback> newFeedbacks = submissionService.copyFeedbackToNewResult(newResult, oldResult);

        assertThat(newFeedbacks).containsExactlyInAnyOrderElementsOf(newResult.getFeedbacks()).hasSameSizeAs(oldFeedbacks);
        Feedback positiveCreditsFeedback = newFeedbacks.stream().filter(f -> "Feedback 1".equals(f.getText())).findFirst().orElseThrow();
        Feedback automaticFeedback = newFeedbacks.stream().filter(f -> f.getType() == FeedbackType.AUTOMATIC).findFirst().orElseThrow();
        Feedback noCreditsFeedback = newFeedbacks.stream().filter(f -> "test".equals(f.getDetailText())).findFirst().orElseThrow();
        Feedback negativeCreditsFeedback = newFeedbacks.stream().filter(f -> f.getCredits() != null && f.getCredits() < 0).findFirst().orElseThrow();
        assertThat(positiveCreditsFeedback.isPositive()).isTrue();
        assertThat(automaticFeedback.isPositive()).isTrue();
        assertThat(noCreditsFeedback.isPositive()).isTrue();
        assertThat(noCreditsFeedback.getCredits()).isZero();
        assertThat(negativeCreditsFeedback.isPositive()).isFalse();
    }
}
