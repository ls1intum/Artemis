package de.tum.cit.aet.artemis.exercise;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.test_repository.PostTestRepository;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.exercise.team.TeamUtilService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;
import de.tum.cit.aet.artemis.plagiarism.test_repository.PlagiarismCaseTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPenaltyPolicy;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.quiz.domain.QuizBatch;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizMode;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.repository.QuizBatchRepository;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseFactory;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

/**
 * Pins which properties {@code GET exercises/{id}/details} and {@code GET participations/{id}/submissions} send.
 * <p>
 * The details route is also reachable with a SCORPIO tool token, so its consumer cannot be read in this repository. Each test compares the property names of every object in
 * the response with the recorded ones. A change of {@code exercise-details-properties.json} therefore changes what SCORPIO receives.
 */
class ExerciseDetailsWireContractIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "exdetailswire";

    private static final String STUDENT = TEST_PREFIX + "student1";

    private static final String TUTOR = TEST_PREFIX + "tutor1";

    private static final String INSTRUCTOR = TEST_PREFIX + "instructor1";

    @Autowired
    private JsonMapper objectMapper;

    @Autowired
    private QuizBatchRepository quizBatchRepository;

    @Autowired
    private PlagiarismCaseTestRepository plagiarismCaseRepository;

    @Autowired
    private PostTestRepository postRepository;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepository;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private QuizExerciseUtilService quizExerciseUtilService;

    @Autowired
    private TeamUtilService teamUtilService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private TeamRepository teamRepository;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 0, 1);
        User student = userUtilService.getUserByLogin(STUDENT);
        student.setImageUrl("https://artemis.example/users/" + STUDENT + ".png");
        userTestRepository.save(student);
        User tutor = userUtilService.getUserByLogin(TUTOR);
        tutor.setImageUrl("https://artemis.example/users/" + TUTOR + ".png");
        userTestRepository.save(tutor);
    }

    @Test
    @WithMockUser(username = STUDENT, roles = "USER")
    void details_everyExerciseType_withVisibleResults_hasTheRecordedProperties() throws Exception {
        Course course = courseUtilService.createCourseWithAllExerciseTypesAndParticipationsAndSubmissionsAndResults(TEST_PREFIX, true);
        addRichSubmissions(course);
        TextExercise textExercise = ExerciseUtilService.getFirstExerciseWithType(course, TextExercise.class);
        PlagiarismCase plagiarismCase = addNotifiedPlagiarismCase(textExercise);

        for (Exercise exercise : course.getExercises()) {
            JsonNode response = assertDetailsAsRecorded("visible results, " + exercise.getType(), exercise);
            JsonNode submissions = response.at("/exercise/studentParticipations/0/submissions");
            assertThat(submissions.size()).as("submissions of %s", exercise.getType()).isGreaterThanOrEqualTo(1);
            assertThat(StreamSupport.stream(submissions.spliterator(), false).anyMatch(submission -> submission.path("results").size() > 0))
                    .as("a %s submission carries its visible results", exercise.getType()).isTrue();
            submissions.forEach(submission -> assertStoredValues(submission, exercise));
        }
        // exercise, categories, access, Athena configuration, participations with submissions, results, plagiarism case
        JsonNode textResponse = assertThatDb(() -> getJson("/api/exercise/exercises/" + textExercise.getId() + "/details")).hasBeenCalledAtMostTimes(7);
        assertThat(textResponse.at("/plagiarismCaseInfo/id").asLong()).isEqualTo(plagiarismCase.getId());
        assertThat(textResponse.at("/plagiarismCaseInfo/verdict").asString()).isEqualTo(PlagiarismVerdict.WARNING.name());
        assertThat(textResponse.at("/plagiarismCaseInfo/createdByContinuousPlagiarismControl").asBoolean()).isTrue();
        assertThat(textResponse.path("plagiarismCaseInfo")).hasSize(3);
        JsonNode quizResponse = getJson("/api/exercise/exercises/" + ExerciseUtilService.getFirstExerciseWithType(course, QuizExercise.class).getId() + "/details");
        assertThat(quizResponse.at("/exercise/quizBatches")).as("the synchronized quiz reports its batch").hasSize(1);
    }

    @Test
    @WithMockUser(username = STUDENT, roles = "USER")
    void details_everyExerciseType_beforeTheAssessmentDueDate_hasTheRecordedProperties() throws Exception {
        Course course = courseUtilService.createCourseWithAllExerciseTypesAndParticipationsAndSubmissionsAndResults(TEST_PREFIX, false);
        for (Exercise exercise : course.getExercises()) {
            JsonNode response = assertDetailsAsRecorded("before the assessment due date, " + exercise.getType(), exercise);
            if (!(exercise instanceof ProgrammingExercise) && !(exercise instanceof QuizExercise)) {
                assertThat(response.at("/exercise/studentParticipations/0/submissions/0").has("results")).as("manual results of %s stay hidden", exercise.getType()).isFalse();
            }
        }
    }

    @Test
    @WithMockUser(username = STUDENT, roles = "USER")
    void details_teamExercises_haveTheRecordedProperties() throws Exception {
        User student = userUtilService.getUserByLogin(STUDENT);
        User tutor = userUtilService.getUserByLogin(TUTOR);

        Course textCourse = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("team wire text", TEST_PREFIX);
        TextExercise textExercise = ExerciseUtilService.getFirstExerciseWithType(textCourse, TextExercise.class);
        textExercise.setMode(ExerciseMode.TEAM);
        textExercise = exerciseRepository.save(textExercise);
        Team textTeam = teamUtilService.createTeam(Set.of(student, userUtilService.getUserByLogin(TEST_PREFIX + "student2")), tutor, textExercise, TEST_PREFIX + "textteam");
        textTeam.setImage("data:image/png;base64,iVBORw0KGgo=");
        textTeam = teamRepository.save(textTeam);
        StudentParticipation textParticipation = participationUtilService.addTeamParticipationForExercise(textExercise, textTeam.getId());
        TextSubmission textSubmission = new TextSubmission();
        textSubmission.setText("team text");
        addSubmissionWithResult(textParticipation, textSubmission, AssessmentType.AUTOMATIC);

        Course programmingCourse = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        ProgrammingExercise programmingExercise = ExerciseUtilService.getFirstExerciseWithType(programmingCourse, ProgrammingExercise.class);
        programmingExercise.setMode(ExerciseMode.TEAM);
        programmingExercise.setReleaseDate(ZonedDateTime.now().minusDays(1));
        programmingExercise = exerciseRepository.save(programmingExercise);
        Team programmingTeam = teamUtilService.createTeam(Set.of(student), tutor, programmingExercise, TEST_PREFIX + "progteam");
        programmingTeam.setImage("data:image/png;base64,iVBORw0KGgo=");
        programmingTeam = teamRepository.save(programmingTeam);
        ProgrammingExerciseStudentParticipation teamParticipationToSave = ParticipationFactory.generateTeamProgrammingExerciseStudentParticipation(programmingExercise,
                programmingTeam);
        teamParticipationToSave.setBranch("main");
        ProgrammingExerciseStudentParticipation programmingParticipation = studentParticipationRepository.save(teamParticipationToSave);
        ProgrammingSubmission programmingSubmission = new ProgrammingSubmission();
        programmingSubmission.setCommitHash("abc123");
        addSubmissionWithResult(programmingParticipation, programmingSubmission, AssessmentType.AUTOMATIC);

        for (Exercise exercise : List.of(textExercise, programmingExercise)) {
            JsonNode response = assertDetailsAsRecorded("team, " + exercise.getType(), exercise);
            assertThat(response.at("/exercise/studentAssignedTeamId").isNumber()).as("team id of %s", exercise.getType()).isTrue();
            assertThat(response.at("/exercise/studentParticipations/0/team/students/0/login").asString()).isEqualTo(STUDENT);
            assertThat(response.at("/exercise/studentParticipations/0/team/owner/login").asString()).isEqualTo(TUTOR);
        }
    }

    @Test
    @WithMockUser(username = STUDENT, roles = "USER")
    void details_teamExerciseWithIndividualPracticeParticipation_reportsTeamAndPracticeParticipation() throws Exception {
        User student = userUtilService.getUserByLogin(STUDENT);
        User tutor = userUtilService.getUserByLogin(TUTOR);

        Course textCourse = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("team practice wire text", TEST_PREFIX);
        TextExercise textExercise = ExerciseUtilService.getFirstExerciseWithType(textCourse, TextExercise.class);
        textExercise.setMode(ExerciseMode.TEAM);
        textExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        textExercise = exerciseRepository.save(textExercise);
        Team team = teamUtilService.createTeam(Set.of(student, userUtilService.getUserByLogin(TEST_PREFIX + "student2")), tutor, textExercise, TEST_PREFIX + "practiceteam");
        StudentParticipation teamParticipation = participationUtilService.addTeamParticipationForExercise(textExercise, team.getId());
        StudentParticipation practiceParticipation = participationUtilService.createAndSavePracticeParticipationForExercise(textExercise, STUDENT);
        TextSubmission practiceSubmission = new TextSubmission();
        practiceSubmission.setText("practice text");
        addSubmissionWithResult(practiceParticipation, practiceSubmission, AssessmentType.AUTOMATIC);

        JsonNode response = assertDetailsAsRecorded("team with individual practice, text", textExercise);

        JsonNode participations = response.at("/exercise/studentParticipations");
        assertThat(participations).as("the team participation and the own practice participation").hasSize(2);
        JsonNode teamNode = StreamSupport.stream(participations.spliterator(), false).filter(node -> !node.path("testRun").asBoolean(false)).findFirst().orElseThrow();
        JsonNode practiceNode = StreamSupport.stream(participations.spliterator(), false).filter(node -> node.path("testRun").asBoolean(false)).findFirst().orElseThrow();
        assertThat(teamNode.path("id").asLong()).isEqualTo(teamParticipation.getId());
        assertThat(teamNode.at("/team/students/0/login").isString()).isTrue();
        assertThat(practiceNode.path("id").asLong()).isEqualTo(practiceParticipation.getId());
        assertThat(practiceNode.at("/student/login").asString()).isEqualTo(STUDENT);
        assertThat(practiceNode.has("team")).isFalse();
    }

    @Test
    @WithMockUser(username = STUDENT, roles = "USER")
    void details_programmingExercise_forStudentAndTutor_hasTheRecordedProperties() throws Exception {
        Course course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        ProgrammingExercise exercise = ExerciseUtilService.getFirstExerciseWithType(course, ProgrammingExercise.class);
        exercise.setTestRepositoryUri("http://localhost:8080/git/TST/tst-tests.git");
        exercise.setReleaseDate(ZonedDateTime.now().minusDays(1));
        exercise = exerciseRepository.save(exercise);
        SubmissionPenaltyPolicy policy = new SubmissionPenaltyPolicy();
        policy.setActive(true);
        policy.setSubmissionLimit(5);
        policy.setExceedingPenalty(1.5);
        programmingExerciseUtilService.addSubmissionPolicyToExercise(policy, exercise);

        ProgrammingExerciseStudentParticipation participation = ParticipationFactory.generateIndividualProgrammingExerciseStudentParticipation(exercise,
                userUtilService.getUserByLogin(STUDENT));
        participation.setRepositoryUri("http://user@localhost:8080/git/TST/tst-" + STUDENT + ".git");
        participation.setIndividualDueDate(ZonedDateTime.now().plusDays(3));
        participation.setPresentationScore(2.0);
        participation = studentParticipationRepository.save(participation);
        ProgrammingSubmission submission = new ProgrammingSubmission();
        submission.setCommitHash("def456");
        submission.setBuildFailed(true);
        addSubmissionWithResult(participation, submission, AssessmentType.AUTOMATIC);

        JsonNode studentResponse = assertDetailsAsRecorded("student, programming", exercise);
        assertThat(studentResponse.at("/exercise/submissionPolicy/type").asString()).isEqualTo("submission_penalty");
        assertThat(studentResponse.at("/exercise/studentParticipations/0/type").asString()).isEqualTo("programming");
        assertThat(studentResponse.at("/exercise/studentParticipations/0").has("userIndependentRepositoryUri")).isTrue();
        assertThat(studentResponse.at("/exercise").has("testRepositoryUri")).as("students never see the test repository").isFalse();

        userUtilService.changeUser(TUTOR);
        JsonNode tutorResponse = assertDetailsAsRecorded("tutor, programming", exercise);
        assertThat(tutorResponse.at("/exercise").has("testRepositoryUri")).as("the owner details projection also hides the test repository from tutors").isFalse();
    }

    @Test
    @WithMockUser(username = STUDENT, roles = "USER")
    void details_batchedQuizWithQuestions_forStudentAndTutor_hasTheRecordedProperties() throws Exception {
        Course course = courseUtilService.createCourse();
        userUtilService.enrollPrefixedUsersInCourse(course, TEST_PREFIX);
        QuizExercise quiz = quizExerciseUtilService.createAndSaveQuizWithAllQuestionTypes(course, ZonedDateTime.now().minusHours(2), null, null, QuizMode.BATCHED);
        QuizBatch batch = QuizExerciseFactory.generateQuizBatch(quiz, ZonedDateTime.now().minusHours(1));
        batch.setPassword("12345678");
        batch = quizBatchRepository.save(batch);
        StudentParticipation participation = participationUtilService.createAndSaveParticipationForExercise(quiz, STUDENT);
        QuizSubmission submission = new QuizSubmission();
        submission.setScoreInPoints(2.0);
        submission.setQuizBatch(batch.getId());
        addSubmissionWithResult(participation, submission, AssessmentType.AUTOMATIC);

        JsonNode studentResponse = assertDetailsAsRecorded("student, quiz with questions", quiz);
        assertThat(studentResponse.at("/exercise/quizBatches/0/password").asString()).isEqualTo("12345678");
        assertThat(studentResponse.at("/exercise/studentParticipations/0/submissions/0/quizBatch").asLong()).isEqualTo(batch.getId());

        userUtilService.changeUser(TEST_PREFIX + "student2");
        JsonNode otherStudentResponse = assertDetailsAsRecorded("without a batch, quiz with questions", quiz);
        assertThat(otherStudentResponse.at("/exercise").has("quizBatches")).as("a student never sees the batch of another student").isFalse();

        userUtilService.changeUser(TUTOR);
        assertDetailsAsRecorded("without a batch, quiz with questions", quiz);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR, roles = "USER")
    void submissions_everyExerciseType_haveTheRecordedProperties() throws Exception {
        Course course = courseUtilService.createCourseWithAllExerciseTypesAndParticipationsAndSubmissionsAndResults(TEST_PREFIX, true);
        addRichSubmissions(course);
        for (Exercise exercise : course.getExercises()) {
            for (StudentParticipation participation : exercise.getStudentParticipations()) {
                JsonNode response = assertSubmissionsAsRecorded("submissions, " + exercise.getType(), participation.getId());
                assertThat(response.at("/0/participation/exercise/type").asString()).isEqualTo(exercise.getType());
                assertThat(StreamSupport.stream(response.spliterator(), false).anyMatch(submission -> submission.at("/results/0/assessor/login").asString("").equals(TUTOR)))
                        .as("the assessor of a %s result", exercise.getType()).isTrue();
            }
        }
    }

    @Test
    @WithMockUser(username = INSTRUCTOR, roles = "USER")
    void submissions_teamAndProgrammingParticipations_haveTheRecordedProperties() throws Exception {
        Course course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        ProgrammingExercise exercise = ExerciseUtilService.getFirstExerciseWithType(course, ProgrammingExercise.class);
        exercise.setMode(ExerciseMode.TEAM);
        exercise = exerciseRepository.save(exercise);
        Team team = teamUtilService.createTeam(Set.of(userUtilService.getUserByLogin(STUDENT)), userUtilService.getUserByLogin(TUTOR), exercise, TEST_PREFIX + "substeam");
        team.setImage("data:image/png;base64,iVBORw0KGgo=");
        team = teamRepository.save(team);
        ProgrammingExerciseStudentParticipation participation = ParticipationFactory.generateTeamProgrammingExerciseStudentParticipation(exercise, team);
        participation.setRepositoryUri("http://localhost:8080/git/TST/tst-team.git");
        participation.setBranch("main");
        participation = studentParticipationRepository.save(participation);
        ProgrammingSubmission submission = new ProgrammingSubmission();
        submission.setCommitHash("0123456789abcdef");
        addSubmissionWithResult(participation, submission, AssessmentType.SEMI_AUTOMATIC);
        addSubmissionWithResult(participation, new ProgrammingSubmission(), AssessmentType.AUTOMATIC);

        JsonNode response = assertSubmissionsAsRecorded("submissions, team programming", participation.getId());
        assertThat(response).hasSize(2);
        assertThat(response.at("/0/participation/type").asString()).isEqualTo("programming");
        assertThat(response.at("/0/participation/team/shortName").asString()).isEqualTo(TEST_PREFIX + "substeam");
    }

    @Test
    @WithMockUser(username = INSTRUCTOR, roles = "USER")
    void submissions_examExerciseParticipation_hasTheRecordedProperties() throws Exception {
        TextExercise examExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(TEST_PREFIX);
        StudentParticipation participation = participationUtilService.createAndSaveParticipationForExercise(examExercise, STUDENT);
        TextSubmission submission = new TextSubmission();
        submission.setText("exam text");
        addSubmissionWithResult(participation, submission, AssessmentType.SEMI_AUTOMATIC);

        JsonNode response = assertSubmissionsAsRecorded("submissions, exam text", participation.getId());
        assertThat(response.at("/0/participation/exercise/type").asString()).isEqualTo("text");
    }

    @Test
    @WithMockUser(username = STUDENT, roles = "USER")
    void details_doesNotQueryPerParticipationOrResult() throws Exception {
        Course course = courseUtilService.createCourseWithAllExerciseTypesAndParticipationsAndSubmissionsAndResults(TEST_PREFIX, true);
        addRichSubmissions(course);
        addRichSubmissions(course);
        TextExercise textExercise = ExerciseUtilService.getFirstExerciseWithType(course, TextExercise.class);
        assertThatDb(() -> request.get("/api/exercise/exercises/" + textExercise.getId() + "/details", HttpStatus.OK, String.class)).hasBeenCalledAtMostTimes(7);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR, roles = "USER")
    void submissions_doNotQueryPerSubmissionOrResult() throws Exception {
        Course course = courseUtilService.createCourseWithAllExerciseTypesAndParticipationsAndSubmissionsAndResults(TEST_PREFIX, true);
        addRichSubmissions(course);
        addRichSubmissions(course);
        StudentParticipation participation = ExerciseUtilService.getFirstExerciseWithType(course, TextExercise.class).getStudentParticipations().iterator().next();
        assertThatDb(() -> request.get("/api/exercise/participations/" + participation.getId() + "/submissions", HttpStatus.OK, String.class)).hasBeenCalledAtMostTimes(5);
    }

    // ---------------------------------------------------------------- fixtures

    /**
     * Gives every participation of the course a second submission that sets the fields specific to its type, with one
     * completed result by the tutor and one result still in progress, so both the result filter and the assessor
     * filter have something to remove.
     */
    private void addRichSubmissions(Course course) {
        for (Exercise exercise : course.getExercises()) {
            StudentParticipation participation = exercise.getStudentParticipations().iterator().next();
            Submission submission = switch (exercise) {
                case TextExercise ignored -> {
                    TextSubmission text = new TextSubmission();
                    text.setText("second text");
                    text.setLanguage(Language.GERMAN);
                    yield text;
                }
                case ProgrammingExercise ignored -> {
                    ProgrammingSubmission programming = new ProgrammingSubmission();
                    programming.setCommitHash("fedcba9876543210");
                    programming.setBuildFailed(true);
                    yield programming;
                }
                case QuizExercise ignored -> {
                    QuizSubmission quiz = new QuizSubmission();
                    quiz.setScoreInPoints(1.5);
                    yield quiz;
                }
                case FileUploadExercise ignored -> {
                    FileUploadSubmission fileUpload = new FileUploadSubmission();
                    fileUpload.setFilePath("/api/core/files/file-upload-exercises/1/submissions/2/file.png");
                    yield fileUpload;
                }
                default -> {
                    ModelingSubmission modeling = new ModelingSubmission();
                    modeling.setModel("{\"elements\":[]}");
                    modeling.setExplanationText("why");
                    yield modeling;
                }
            };
            Result completed = addSubmissionWithResult(participation, submission, AssessmentType.SEMI_AUTOMATIC);
            completed.setAssessor(userUtilService.getUserByLogin(TUTOR));
            completed.setHasComplaint(false);
            resultRepository.save(completed);
            Result inProgress = new Result();
            inProgress.setSubmission(submission);
            inProgress.setExerciseId(exercise.getId());
            inProgress.setAssessmentType(AssessmentType.MANUAL);
            inProgress.setAssessor(userUtilService.getUserByLogin(TUTOR));
            resultRepository.save(inProgress);
        }
    }

    private Result addSubmissionWithResult(StudentParticipation participation, Submission submission, AssessmentType assessmentType) {
        submission.setSubmitted(true);
        submission.setType(SubmissionType.MANUAL);
        submission.setSubmissionDate(ZonedDateTime.now().minusMinutes(30));
        submission.setParticipation(participation);
        submission = submissionRepository.save(submission);
        Result result = new Result();
        result.setSubmission(submission);
        result.setExerciseId(participation.getExercise().getId());
        result.setAssessmentType(assessmentType);
        result.setCompletionDate(ZonedDateTime.now().minusMinutes(20));
        result.setRated(true);
        result.setSuccessful(true);
        result.setScore(80.0);
        result.setCorrectionRound(1);
        return resultRepository.save(result);
    }

    private PlagiarismCase addNotifiedPlagiarismCase(Exercise exercise) {
        PlagiarismCase plagiarismCase = new PlagiarismCase();
        plagiarismCase.setExercise(exercise);
        plagiarismCase.setStudent(userUtilService.getUserByLogin(STUDENT));
        plagiarismCase.setVerdict(PlagiarismVerdict.WARNING);
        plagiarismCase.setCreatedByContinuousPlagiarismControl(true);
        plagiarismCase = plagiarismCaseRepository.save(plagiarismCase);
        assertThat(plagiarismCaseRepository.findNotifiedCaseInfo(plagiarismCase.getStudent().getId(), exercise.getId())).isEmpty();
        Post post = new Post();
        post.setAuthor(userUtilService.getUserByLogin(INSTRUCTOR));
        post.setTitle("Plagiarism case");
        post.setContent("Plagiarism case");
        post.setVisibleForStudents(true);
        post.setPlagiarismCase(plagiarismCase);
        post = postRepository.save(post);
        plagiarismCase.setPost(post);
        var notified = plagiarismCaseRepository.save(plagiarismCase);
        assertThat(plagiarismCaseRepository.findNotifiedCaseInfo(userUtilService.getUserByLogin(TEST_PREFIX + "student2").getId(), exercise.getId())).isEmpty();
        return notified;
    }

    // ---------------------------------------------------------------- comparison with the recorded properties

    private JsonNode getJson(String url) throws Exception {
        return objectMapper.readTree(request.get(url, HttpStatus.OK, String.class));
    }

    private JsonNode assertDetailsAsRecorded(String scenario, Exercise exercise) throws Exception {
        JsonNode response = getJson("/api/exercise/exercises/" + exercise.getId() + "/details");
        assertPropertiesAsRecorded(scenario, response);
        assertThat(response.at("/exercise/id").asLong()).isEqualTo(exercise.getId());
        assertThat(response.at("/exercise/title").asString()).isEqualTo(exercise.getTitle());
        assertThat(response.at("/exercise/maxPoints").asDouble()).isEqualTo(exercise.getMaxPoints());
        return response;
    }

    private JsonNode assertSubmissionsAsRecorded(String scenario, long participationId) throws Exception {
        JsonNode response = getJson("/api/exercise/participations/" + participationId + "/submissions");
        assertPropertiesAsRecorded(scenario, response);
        return response;
    }

    private void assertStoredValues(JsonNode submission, Exercise exercise) {
        for (JsonNode result : submission.path("results")) {
            Result stored = resultRepository.findById(result.path("id").asLong()).orElseThrow();
            if (stored.getCompletionDate() == null) {
                assertThat(exercise).as("only a quiz shows all its results, because it has no manual assessment").isInstanceOf(QuizExercise.class);
                continue;
            }
            assertThat(result.path("score").asDouble()).isEqualTo(stored.getScore());
            assertThat(result.path("assessmentType").asString()).isEqualTo(stored.getAssessmentType().name());
        }
        switch (submissionRepository.findById(submission.path("id").asLong()).orElseThrow()) {
            case TextSubmission text -> assertThat(submission.path("text").asString(null)).isEqualTo(text.getText());
            case ProgrammingSubmission programming -> assertThat(submission.path("commitHash").asString(null)).isEqualTo(programming.getCommitHash());
            default -> {
                // the recorded properties are enough
            }
        }
    }

    private void assertPropertiesAsRecorded(String scenario, JsonNode response) throws IOException {
        Map<String, Set<String>> properties = new TreeMap<>();
        collectProperties("$", response, properties);
        Map<String, String> actual = new TreeMap<>();
        properties.forEach((path, names) -> actual.put(path, String.join(", ", names)));
        Map<String, Map<String, String>> recorded = objectMapper.readValue(new ClassPathResource("test-data/exercise/exercise-details-properties.json").getInputStream(),
                new TypeReference<>() {
                });
        assertThat(actual).as("properties of: %s", scenario).isEqualTo(recorded.get(scenario));
    }

    /** Collects the property names of every object by its path. The elements of an array share one path. */
    private static void collectProperties(String path, JsonNode node, Map<String, Set<String>> properties) {
        if (node.isObject()) {
            properties.computeIfAbsent(path, ignored -> new TreeSet<>()).addAll(node.propertyNames());
            node.properties().forEach(property -> collectProperties(path + "." + property.getKey(), property.getValue(), properties));
        }
        else if (node.isArray()) {
            node.forEach(element -> collectProperties(path + "[]", element, properties));
        }
    }
}
