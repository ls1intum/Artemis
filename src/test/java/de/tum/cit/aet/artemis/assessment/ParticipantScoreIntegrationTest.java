package de.tum.cit.aet.artemis.assessment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.score.CourseScoreRowDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.CourseScoreSummaryDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.OwnExerciseScoreDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.ScoreDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.ScorePageRequestDTO;
import de.tum.cit.aet.artemis.assessment.repository.GradingScaleRepository;
import de.tum.cit.aet.artemis.assessment.repository.ResultGradeRepository;
import de.tum.cit.aet.artemis.assessment.service.AssessmentScoreService;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.assessment.util.GradingScaleFactory;
import de.tum.cit.aet.artemis.atlas.competency.util.CompetencyUtilService;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseExercisesForOverviewDTO;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeInformationDTO;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeOverviewDTO;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeScoreDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentDTO;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.exercise.team.TeamUtilService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.util.AsyncDeletionTestUtilService;
import de.tum.cit.aet.artemis.lecture.domain.ExerciseUnit;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.repository.LectureUnitRepository;
import de.tum.cit.aet.artemis.lecture.util.LectureUtilService;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.modeling.util.ModelingExerciseUtilService;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismCaseRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizMode;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseFactory;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationLocalCILocalVCTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class ParticipantScoreIntegrationTest extends AbstractSpringIntegrationLocalCILocalVCTest {

    private static final String TEST_PREFIX = "participantscoreintegrationtest";

    private Long idOfExam;

    private Long courseId;

    private Long idOfIndividualTextExercise;

    private Long idOfTeamTextExercise;

    private Long idOfExerciseUnit;

    private TextExercise textExercise;

    private TextExercise examTextExercise;

    private ProgrammingExercise programmingExercise;

    private Exam exam;

    private User student1;

    @Autowired
    private AsyncDeletionTestUtilService asyncDeletionTestUtilService;

    @Autowired
    private TeamRepository teamRepository;

    @Autowired
    private PlagiarismCaseRepository plagiarismCaseRepository;

    @Autowired
    private LectureUnitRepository lectureUnitRepository;

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepository;

    @Autowired
    private AssessmentScoreService assessmentScoreService;

    @Autowired
    private ResultGradeRepository resultGradeRepository;

    @Autowired
    private ResultService resultService;

    @Autowired
    private GradingScaleRepository gradingScaleRepository;

    @Autowired
    private CompetencyUtilService competencyUtilService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private LectureUtilService lectureUtilService;

    @Autowired
    private TeamUtilService teamUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    private Course course;

    private ModelingExercise modelingExercise;

    private StudentParticipation studentTextParticipation;

    private StudentParticipation teamTextParticipation;

    @Autowired
    private ModelingExerciseUtilService modelingExerciseUtilService;

    @BeforeEach
    void setupTestScenario() throws Exception {
        ZonedDateTime pastTimestamp = ZonedDateTime.now().minusDays(5);
        // creating the users student1, tutor1 and instructors1
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 0, 1);

        Lecture lecture = lectureUtilService.createEnrolledCourseWithLecture(TEST_PREFIX, true);
        course = lecture.getCourse();

        courseId = course.getId();

        textExercise = textExerciseUtilService.createIndividualTextExercise(course, pastTimestamp, pastTimestamp, pastTimestamp);
        ExerciseUnit exerciseUnit = lectureUtilService.createExerciseUnit(textExercise, lecture);
        lecture = lectureUtilService.addLectureUnitsToLecture(lecture, List.of(exerciseUnit));
        idOfExerciseUnit = lecture.getLectureUnits().getFirst().getId();

        competencyUtilService.createCompetencyWithExercise(course, textExercise);

        idOfIndividualTextExercise = textExercise.getId();
        Exercise teamExercise = textExerciseUtilService.createTeamTextExercise(course, pastTimestamp, pastTimestamp, pastTimestamp);
        idOfTeamTextExercise = teamExercise.getId();
        student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        modelingExercise = modelingExerciseUtilService.addModelingExerciseToCourse(course);

        User tutor1 = userTestRepository.findOneByLogin(TEST_PREFIX + "tutor1").orElseThrow();
        Long idOfTeam1 = teamUtilService.createTeam(Set.of(student1), tutor1, teamExercise, TEST_PREFIX + "team1").getId();

        // Creating result for student1
        studentTextParticipation = (StudentParticipation) participationUtilService
                .createParticipationSubmissionAndResult(idOfIndividualTextExercise, student1, 10.0, 10.0, 50, true).getSubmission().getParticipation();
        // Creating result for team1
        Team team = teamRepository.findById(idOfTeam1).orElseThrow();
        teamTextParticipation = (StudentParticipation) participationUtilService.createParticipationSubmissionAndResult(idOfTeamTextExercise, team, 10.0, 10.0, 50, true)
                .getSubmission().getParticipation();

        // setting up exam
        exam = examUtilService.addExamWithUser(course, student1, true, pastTimestamp, pastTimestamp, pastTimestamp);

        idOfExam = exam.getId();
        examTextExercise = textExerciseUtilService.createTextExerciseForExam(exam.getExerciseGroups().getFirst());

        programmingExercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(1), course);
        programmingExercise = exerciseRepository.save(programmingExercise);
        course.addExercises(programmingExercise);
        courseRepository.save(course);
        participationUtilService.createParticipationSubmissionAndResult(examTextExercise.getId(), student1, 10.0, 10.0, 50, true);

    }

    @ParameterizedTest
    @CsvSource({ "false,,", "true,,", "false,,true", "true,,true", "false,60,true", "true,60,true", "false,60,false", "true,60,false" })
    void preliminaryResultsDoNotReplaceOfficialScores(boolean team, Double score, Boolean successful) {
        programmingExercise.setMode(team ? ExerciseMode.TEAM : ExerciseMode.INDIVIDUAL);
        programmingExercise = exerciseRepository.save(programmingExercise);
        StudentParticipation participation;
        if (team) {
            Team programmingTeam = new Team();
            programmingTeam.setShortName(TEST_PREFIX + "programming");
            programmingTeam.setExercise(programmingExercise);
            programmingTeam.addStudents(student1);
            programmingTeam = teamRepository.save(programmingTeam);
            participation = participationUtilService.addTeamParticipationForExercise(programmingExercise, programmingTeam.getId());
        }
        else {
            participation = participationUtilService.createAndSaveParticipationForExercise(programmingExercise, student1.getLogin());
        }
        var submission = participationUtilService.addSubmission(participation, new ProgrammingSubmission().submitted(true).submissionDate(ZonedDateTime.now().minusHours(1)));
        var official = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, ZonedDateTime.now().minusMinutes(30), submission);
        var preliminary = new Result();
        preliminary.setSubmission(official.getSubmission());
        preliminary.setExerciseId(participation.getExercise().getId());
        preliminary.setAssessmentType(AssessmentType.AUTOMATIC_ATHENA);
        preliminary.setRated(true);
        preliminary.setScore(score);
        preliminary.setSuccessful(successful);
        preliminary.setCompletionDate(ZonedDateTime.now().plusMinutes(5));
        preliminary = resultRepository.save(preliminary);

        assertThat(resultGradeRepository.findLatestGradeRelevantResultWithCompletionDate(participation.getId())).get().extracting(Result::getId).isEqualTo(official.getId());
        var exerciseId = participation.getExercise().getId();
        assertThat(resultRepository.findLatestScoresForStudent(Set.of(exerciseId), student1.getId(), true))
                .containsExactly(new OwnExerciseScoreDTO(exerciseId, official.getScore()));

        official.setAssessmentType(AssessmentType.AUTOMATIC_ATHENA);
        resultRepository.save(official);
        assertThat(resultRepository.findLatestScoresForStudent(Set.of(exerciseId), student1.getId(), false)).isEmpty();
        assertThat(resultRepository.findStudentIdsWithEligibleResults(exerciseId)).isEmpty();
        assertThat(resultGradeRepository.findLatestGradeRelevantResultWithCompletionDate(participation.getId())).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({ "false", "true" })
    void successfulTextAthenaAssessmentRemainsGradeRelevant(boolean team) {
        var participation = team ? teamTextParticipation : studentTextParticipation;
        var official = resultRepository.findFirstWithSubmissionsByParticipationIdOrderByCompletionDateDesc(participation.getId()).orElseThrow();
        official.setAssessmentType(AssessmentType.AUTOMATIC_ATHENA);
        official.setSuccessful(true);
        resultRepository.save(official);

        assertThat(resultGradeRepository.findLatestGradeRelevantResultWithCompletionDate(participation.getId())).get().extracting(Result::getId).isEqualTo(official.getId());
        var exerciseId = participation.getExercise().getId();
        assertThat(resultRepository.findLatestScoresForStudent(Set.of(exerciseId), student1.getId(), true))
                .containsExactly(new OwnExerciseScoreDTO(exerciseId, official.getScore()));
    }

    private void testAllPreAuthorize() throws Exception {
        request.get("/api/assessment/courses/" + courseId + "/grade-scores/overview", HttpStatus.FORBIDDEN, CourseGradeOverviewDTO.class);
        request.getList("/api/assessment/courses/" + courseId + "/course-scores", HttpStatus.FORBIDDEN, ScoreDTO.class);
        request.getList("/api/assessment/exams/" + idOfExam + "/exam-scores", HttpStatus.FORBIDDEN, ScoreDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testAll_asTutor() throws Exception {
        this.testAllPreAuthorize();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testAll_asStudent() throws Exception {
        this.testAllPreAuthorize();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteParticipation_asInstructorOfCourse_shouldDeleteParticipation() throws Exception {
        // The exercise must have a short name because otherwise the corresponding audit event is too long for the database
        textExerciseUtilService.renameTextExercise(textExercise, "1");

        List<StudentParticipation> participations = studentParticipationRepository.findByExerciseIdAndStudentId(idOfIndividualTextExercise, student1.getId());
        assertThat(participations).isNotEmpty();

        for (StudentParticipation studentParticipation : participations) {
            participationUtilService.createSubmissionAndResult(studentParticipation, 30, false);
        }
        participations = studentParticipationRepository.findByExerciseIdAndStudentId(idOfIndividualTextExercise, student1.getId());
        assertThat(participations).isNotEmpty();

        for (StudentParticipation studentParticipation : participations) {
            request.delete("/api/exercise/participations/" + studentParticipation.getId(), HttpStatus.OK);
        }
        participations = studentParticipationRepository.findByExerciseIdAndStudentId(idOfIndividualTextExercise, student1.getId());
        assertThat(participations).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteExercise_asInstructorOfCourse_shouldDeleteExercise() throws Exception {
        request.delete("/api/text/text-exercises/" + idOfIndividualTextExercise, HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitExerciseDeletion(idOfIndividualTextExercise);
        assertThat(exerciseRepository.existsById(idOfIndividualTextExercise)).isFalse();
        assertThat(lectureUnitRepository.existsById(idOfExerciseUnit)).isFalse();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void deleteCourse_asAdmin_shouldDeleteExercise() throws Exception {
        request.delete("/api/admin/courses/" + courseId, HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitCourseDeletion(courseId);
        assertThat(courseRepository.existsById(courseId)).isFalse();
        assertThat(exerciseRepository.existsById(idOfIndividualTextExercise)).isFalse();
        assertThat(exerciseRepository.existsById(idOfTeamTextExercise)).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getCourseScores_asInstructorOfCourse_shouldReturnCourseScores() throws Exception {
        userUtilService.enrollUserInCourse(student1, course, CourseRole.TEACHING_ASSISTANT);
        userUtilService.addEditorToCourse(TEST_PREFIX + "editor1", course);
        queryInterceptor.startQueryCount();
        List<ScoreDTO> courseScores = request.getList("/api/assessment/courses/" + courseId + "/course-scores", HttpStatus.OK, ScoreDTO.class);
        assertThat(courseScores).hasSize(4);
        ScoreDTO scoreOfStudent1 = courseScores.stream().filter(scoreDTO -> scoreDTO.studentId() == student1.getId()).findFirst().orElseThrow();
        assertThat(scoreOfStudent1.studentLogin()).isEqualTo(TEST_PREFIX + "student1");
        assertThat(scoreOfStudent1.pointsAchieved()).isEqualTo(10.0);
        assertThat(scoreOfStudent1.scoreAchieved()).isEqualTo(33.3);
        assertThat(scoreOfStudent1.regularPointsAchievable()).isEqualTo(30.0);
        assertThat(courseScores).extracting(ScoreDTO::studentLogin).containsExactlyInAnyOrder(TEST_PREFIX + "student1", TEST_PREFIX + "student2", TEST_PREFIX + "tutor1",
                TEST_PREFIX + "instructor1");
        assertThat(courseScores).filteredOn(score -> score.studentId() != student1.getId()).allSatisfy(score -> {
            assertThat(score.pointsAchieved()).isZero();
            assertThat(score.scoreAchieved()).isZero();
        });
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains("problem_statement") || sql.contains(" from team "));
    }

    @ParameterizedTest
    @CsvSource({ "INCLUDED_AS_BONUS,false,10", "NOT_INCLUDED,false,5", "INCLUDED_COMPLETELY,true,5" })
    @WithMockUser(username = TEST_PREFIX + "instructor1")
    void getCourseScores_respectsReleaseAndBonusRules(IncludedInOverallScore inclusion, boolean future, double expectedPoints) {
        textExercise.setIncludedInOverallScore(inclusion);
        textExercise.setReleaseDate(future ? ZonedDateTime.now().plusDays(1) : null);
        exerciseRepository.save(textExercise);

        var scores = assessmentScoreService.calculateCourseScores(course);
        var studentScore = scores.stream().filter(score -> score.studentId() == student1.getId()).findFirst().orElseThrow();
        assertThat(studentScore.pointsAchieved()).isEqualTo(expectedPoints);
        assertThat(studentScore.regularPointsAchievable()).isEqualTo(20);
        assertThat(studentScore.scoreAchieved()).isEqualTo(expectedPoints * 5);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getCourseScores_asInstructorOfCourseWithGradedPresentations_shouldReturnCourseScores() throws Exception {
        GradingScale gradingScale = GradingScaleFactory.generateGradingScaleForCourse(exam.getCourse(), 2, 20.0);
        gradingScaleRepository.save(gradingScale);

        Set<Exercise> exercises = exerciseRepository.findAllExercisesByCourseId(exam.getCourse().getId());
        studentParticipationRepository.getAllParticipationsOfUserInExercises(student1, exercises, false).forEach(participation -> {
            participation.setPresentationScore(100.0);
            studentParticipationRepository.save(participation);
        });

        List<ScoreDTO> courseScores = request.getList("/api/assessment/courses/" + courseId + "/course-scores", HttpStatus.OK, ScoreDTO.class);
        assertThat(courseScores).hasSize(4);
        ScoreDTO scoreOfStudent1 = courseScores.stream().filter(scoreDTO -> scoreDTO.studentId() == student1.getId()).findFirst().orElseThrow();
        assertThat(scoreOfStudent1.studentLogin()).isEqualTo(TEST_PREFIX + "student1");
        assertThat(scoreOfStudent1.pointsAchieved()).isEqualTo(17.5);
        assertThat(scoreOfStudent1.scoreAchieved()).isEqualTo(46.7);
        assertThat(scoreOfStudent1.regularPointsAchievable()).isEqualTo(37.5);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getExamScores_asInstructorOfCourse_shouldReturnExamScores() throws Exception {
        queryInterceptor.startQueryCount();
        List<ScoreDTO> courseScores = request.getList("/api/assessment/exams/" + idOfExam + "/exam-scores", HttpStatus.OK, ScoreDTO.class);
        assertThat(courseScores).hasSize(1);
        ScoreDTO scoreOfStudent1 = courseScores.stream().filter(scoreDTO -> scoreDTO.studentId() == student1.getId()).findFirst().orElseThrow();
        assertThat(scoreOfStudent1.studentLogin()).isEqualTo(TEST_PREFIX + "student1");
        assertThat(scoreOfStudent1.pointsAchieved()).isEqualTo(5.0);
        assertThat(scoreOfStudent1.scoreAchieved()).isEqualTo(5.6);
        assertThat(scoreOfStudent1.regularPointsAchievable()).isEqualTo(90.0);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains("problem_statement") || sql.contains("exam_user ") && sql.contains("exercise_group "));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void examScoresKeepTheLatestRatedParticipationEvenWhenItScoresLess() throws Exception {
        var second = new StudentParticipation();
        second.setAttempt(1);
        second.setParticipant(student1);
        second.setExercise(examTextExercise);
        second.setInitializationDate(ZonedDateTime.now().minusWeeks(2));
        second.setInitializationState(InitializationState.FINISHED);
        participationUtilService.createSubmissionAndResult(studentParticipationRepository.saveAndFlush(second), 30, true);

        var scores = request.getList("/api/assessment/exams/" + idOfExam + "/exam-scores", HttpStatus.OK, ScoreDTO.class);
        assertThat(scores).extracting(ScoreDTO::pointsAchieved).containsExactly(3.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void latestScoresRespectMembershipAndFilterBeforeSelectingTheLatestAttempt() {
        var exerciseIds = Set.of(idOfIndividualTextExercise, idOfTeamTextExercise);
        var other = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        participationUtilService.createSubmissionAndResult(studentTextParticipation, 35, false);
        participationUtilService.createSubmissionAndResult(teamTextParticipation, 80, true);
        var unfinished = participationUtilService.createSubmissionAndResult(teamTextParticipation, 95, true);
        unfinished.setCompletionDate(null);
        resultRepository.save(unfinished);

        queryInterceptor.startQueryCount();
        assertThat(resultRepository.findLatestScoresForStudent(exerciseIds, student1.getId(), false))
                .containsExactlyInAnyOrder(new OwnExerciseScoreDTO(idOfIndividualTextExercise, 35), new OwnExerciseScoreDTO(idOfTeamTextExercise, 80));
        assertThat(resultRepository.findLatestScoresForStudent(exerciseIds, student1.getId(), true))
                .containsExactlyInAnyOrder(new OwnExerciseScoreDTO(idOfIndividualTextExercise, 50), new OwnExerciseScoreDTO(idOfTeamTextExercise, 80));
        assertThat(resultRepository.findLatestScoresForStudent(exerciseIds, other.getId(), false)).isEmpty();
        assertThat(queryInterceptor.getQueryCount()).isEqualTo(3);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains("participant_score"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void competencyRosterIncludesUnratedParticipantsAndCurrentTeamMembers() {
        var other = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        var participation = participationUtilService.createAndSaveParticipationForExercise(textExercise, other.getLogin());
        var result = participationUtilService.createSubmissionAndResult(participation, 0, false);
        assertThat(resultRepository.findStudentIdsWithEligibleResults(idOfIndividualTextExercise)).containsExactlyInAnyOrder(student1.getId(), other.getId());
        result.setCompletionDate(null);
        resultRepository.save(result);
        queryInterceptor.startQueryCount();
        assertThat(resultRepository.findStudentIdsWithEligibleResults(idOfIndividualTextExercise)).containsExactly(student1.getId());
        assertThat(resultRepository.findStudentIdsWithEligibleResults(idOfTeamTextExercise)).containsExactly(student1.getId());
        assertThat(queryInterceptor.getQueryCount()).isEqualTo(2);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains("participant_score") || sql.contains("first_name"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getGradeScoresForCourse() throws Exception {
        // we only consider participations that have no due date or where the due date has passed
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        programmingExercise = exerciseRepository.save(programmingExercise);
        textExercise.setDueDate(null);
        textExercise = exerciseRepository.save(textExercise);

        StudentParticipation programmingParticipation = participationUtilService.createAndSaveParticipationForExercise(programmingExercise, TEST_PREFIX + "student1");
        Submission programmingSubmission = new ProgrammingSubmission();
        // submission date is after the due date, but before the individual due date --> included
        programmingSubmission.setSubmissionDate(programmingExercise.getDueDate().plusMinutes(2));
        programmingParticipation.setIndividualDueDate(programmingExercise.getDueDate().plusMinutes(5));
        programmingSubmission = participationUtilService.addSubmission(programmingParticipation, programmingSubmission);
        Result programmingResult = participationUtilService.addResultToSubmission(programmingParticipation, programmingSubmission);
        programmingResult.setCompletionDate(programmingExercise.getDueDate().minusMinutes(2));
        resultRepository.save(programmingResult);

        StudentParticipation textParticipation = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");
        Submission textSubmission = new TextSubmission();
        textSubmission.setSubmissionDate(ZonedDateTime.now().minusMinutes(2));
        textSubmission = participationUtilService.addSubmission(textParticipation, textSubmission);
        Result textResult = participationUtilService.addResultToSubmission(textParticipation, textSubmission);
        textResult.setCompletionDate(ZonedDateTime.now().minusHours(2));
        resultRepository.save(textResult);

        StudentParticipation modelingParticipation = participationUtilService.createAndSaveParticipationForExercise(modelingExercise, TEST_PREFIX + "student1");
        Submission modelingSubmission = participationUtilService.addSubmission(modelingParticipation, new ModelingSubmission());
        participationUtilService.addResultToSubmission(modelingParticipation, modelingSubmission);

        QuizExercise quizExercise = QuizExerciseFactory.generateQuizExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().minusHours(1), QuizMode.SYNCHRONIZED, course);
        quizExercise = exerciseRepository.save(quizExercise);
        StudentParticipation quizParticipation = participationUtilService.createAndSaveParticipationForExercise(quizExercise, TEST_PREFIX + "student2");
        Submission quizSubmission = new QuizSubmission();
        quizSubmission.setSubmissionDate(ZonedDateTime.now().minusHours(3));
        quizSubmission = participationUtilService.addSubmission(quizParticipation, quizSubmission);
        Result quizResult = participationUtilService.addResultToSubmission(quizParticipation, quizSubmission);
        assertThat(quizExercise.getDueDate()).isNotNull();
        quizResult.setCompletionDate(quizExercise.getDueDate().minusMinutes(2));
        resultRepository.save(quizResult);
        CourseGradeInformationDTO courseGradeInformationDTO = request.get("/api/assessment/courses/" + course.getId() + "/grade-scores", HttpStatus.OK,
                CourseGradeInformationDTO.class);
        assertThat(courseGradeInformationDTO).isNotNull();
        Collection<CourseGradeScoreDTO> courseGradeScoreDTOS = courseGradeInformationDTO.gradeScores();
        // 3 x text, 1 x quiz and 1 x programming should be included. Modeling should be excluded because it has a due date in the future
        assertThat(courseGradeScoreDTOS).hasSize(5);

        var overview = request.get("/api/assessment/courses/" + course.getId() + "/grade-scores/overview", HttpStatus.OK, CourseGradeOverviewDTO.class);
        assertThat(overview.students()).containsExactlyInAnyOrderElementsOf(courseGradeInformationDTO.students());
        assertThat(overview.studentPoints()).isNotEmpty().isEqualTo(courseGradeInformationDTO.studentPoints());
        assertThat(overview.gradeScores()).containsExactlyInAnyOrderElementsOf(courseGradeScoreDTOS.stream()
                .map(grade -> new CourseGradeOverviewDTO.CourseGradeOverviewRowDTO(grade.userId(), grade.exerciseId(), grade.score(), grade.presentationScore())).toList());

        Map<Long, IdsMapValue> expectedValuesMap = new HashMap<>();
        expectedValuesMap.put(programmingParticipation.getId(), new IdsMapValue(programmingExercise.getId(), programmingParticipation.getParticipant().getId(), 100.00));
        expectedValuesMap.put(textParticipation.getId(), new IdsMapValue(textExercise.getId(), textParticipation.getParticipant().getId(), 100.00));
        Team expectedTeam = teamRepository.findWithStudentsById(teamTextParticipation.getParticipant().getId()).orElseThrow();
        for (User student : expectedTeam.getStudents()) {
            expectedValuesMap.put(teamTextParticipation.getId(), new IdsMapValue(teamTextParticipation.getExercise().getId(), student.getId(), 50));
        }
        expectedValuesMap.put(studentTextParticipation.getId(), new IdsMapValue(textExercise.getId(), studentTextParticipation.getParticipant().getId(), 50));
        expectedValuesMap.put(quizParticipation.getId(), new IdsMapValue(quizExercise.getId(), quizParticipation.getParticipant().getId(), 100.00));

        courseGradeScoreDTOS.forEach(gradeScoreDTO -> {
            long participationId = gradeScoreDTO.participationId();
            long exerciseId = gradeScoreDTO.exerciseId();
            long userId = gradeScoreDTO.userId();
            double score = gradeScoreDTO.score();
            assertThat(expectedValuesMap).containsKey(participationId);
            var expectedValuesForParticipation = expectedValuesMap.get(participationId);
            assertThat(exerciseId).isEqualTo(expectedValuesForParticipation.exerciseId());
            assertThat(userId).isEqualTo(expectedValuesForParticipation.studentId());
            assertThat(score).isEqualTo(expectedValuesForParticipation.score());
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void gradeScoresExportSumsLatestSubmittedFeatureBonusesForEachTeamMember() throws Exception {
        User student2 = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        programmingExercise.setMode(ExerciseMode.TEAM);
        programmingExercise.setDueDate(null);
        programmingExercise.setFeatureBonusPoints(10.0);
        programmingExercise = exerciseRepository.save(programmingExercise);
        User tutor = userTestRepository.findOneByLogin(TEST_PREFIX + "tutor1").orElseThrow();
        Team team = teamUtilService.createTeam(Set.of(student1, student2), tutor, programmingExercise, TEST_PREFIX + "feature-team");
        var teamParticipation = participationUtilService.addTeamParticipationForProgrammingExercise(programmingExercise, team);
        Result teamResult = participationUtilService.createSubmissionAndResult(teamParticipation, 70, true);
        teamResult.setAssessor(tutor);
        teamResult.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        teamResult.addFeedback(featureBonus(9));
        resultRepository.save(teamResult);
        saveFeatureAssessment(teamResult.getSubmission(), 4, ZonedDateTime.now());
        saveFeatureAssessment(teamResult.getSubmission(), 8, null);

        ProgrammingExercise individualExercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(10), null, course);
        individualExercise.setShortName("FeatureInd");
        individualExercise.forceNewProjectKey();
        individualExercise.setFeatureBonusPoints(10.0);
        individualExercise = exerciseRepository.save(individualExercise);
        var individualParticipation = participationUtilService.createAndSaveParticipationForExercise(individualExercise, TEST_PREFIX + "student1");
        Result individualResult = participationUtilService.createSubmissionAndResult(individualParticipation, 70, true);
        individualResult.setAssessor(tutor);
        individualResult.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        individualResult.addFeedback(featureBonus(2));
        resultRepository.save(individualResult);

        CourseGradeInformationDTO information = request.get("/api/assessment/courses/" + course.getId() + "/grade-scores", HttpStatus.OK, CourseGradeInformationDTO.class);
        assertThat(information.featureBonusPoints()).containsExactlyInAnyOrderEntriesOf(Map.of(student1.getId(), 6.0, student2.getId(), 4.0));
        var overview = request.get("/api/assessment/courses/" + course.getId() + "/grade-scores/overview", HttpStatus.OK, CourseGradeOverviewDTO.class);
        assertThat(overview.featureBonusPoints()).isEqualTo(information.featureBonusPoints());
        assertThat(information.gradeScores()).filteredOn(score -> score.exerciseId() == programmingExercise.getId()).hasSize(2).allMatch(score -> score.score() == 70);

        programmingExercise.setFeatureBonusPoints(3.0);
        exerciseRepository.save(programmingExercise);
        var afterCapReduction = request.get("/api/assessment/courses/" + course.getId() + "/grade-scores", HttpStatus.OK, CourseGradeInformationDTO.class);
        assertThat(afterCapReduction.featureBonusPoints()).containsExactlyInAnyOrderEntriesOf(Map.of(student1.getId(), 5.0, student2.getId(), 3.0));
    }

    private void saveFeatureAssessment(Submission submission, double points, ZonedDateTime completionDate) {
        Result result = participationUtilService.addResultToSubmission(AssessmentType.SEMI_AUTOMATIC, completionDate, submission, TEST_PREFIX + "tutor1",
                List.of(featureBonus(points / 2), featureBonus(points / 2)));
        result.setRated(true);
        result.setScore(70.0);
        resultRepository.save(result);
    }

    private static Feedback featureBonus(double points) {
        Feedback feedback = new Feedback().type(FeedbackType.MANUAL_UNREFERENCED).credits(0.0);
        feedback.setText("Search");
        feedback.setDetailText("Implemented search across submissions.");
        feedback.setFeatureBonusPoints(points);
        return feedback;
    }

    private record IdsMapValue(long exerciseId, long studentId, double score) {
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void individualPracticeDoesNotChangeTeamScores() {
        Exercise teamExercise = exerciseRepository.findById(idOfTeamTextExercise).orElseThrow();

        StudentParticipation practiceParticipation = participationUtilService.createAndSaveParticipationForExercise(teamExercise, TEST_PREFIX + "student2");
        practiceParticipation.setTestRun(true);
        practiceParticipation = studentParticipationRepository.save(practiceParticipation);

        var before = resultRepository.findEarnedScores(Set.of(idOfTeamTextExercise));
        Result practiceResult = participationUtilService.createSubmissionAndResult(practiceParticipation, 100, true);
        var practiceUser = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        assertThat(resultRepository.findLatestScoresForStudent(Set.of(idOfTeamTextExercise), practiceUser.getId(), false)).isEmpty();
        assertThat(resultRepository.findStudentIdsWithEligibleResults(idOfTeamTextExercise)).containsExactly(student1.getId());
        assertThat(resultRepository.findEarnedScores(Set.of(idOfTeamTextExercise))).containsExactlyElementsOf(before);
        resultService.deleteResult(practiceResult);
        assertThat(resultRepository.findEarnedScores(Set.of(idOfTeamTextExercise))).containsExactlyElementsOf(before);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void individualPracticeCountsOnAnIndividualExercise() {
        Exercise individualExercise = exerciseRepository.findById(idOfIndividualTextExercise).orElseThrow();
        StudentParticipation practiceParticipation = participationUtilService.createAndSaveParticipationForExercise(individualExercise, TEST_PREFIX + "student2");
        practiceParticipation.setTestRun(true);
        practiceParticipation = studentParticipationRepository.save(practiceParticipation);

        participationUtilService.createSubmissionAndResult(practiceParticipation, 100, true);
        assertThat(resultRepository.findLatestScoresForStudent(Set.of(idOfIndividualTextExercise), practiceParticipation.getParticipant().getId(), true))
                .containsExactly(new OwnExerciseScoreDTO(idOfIndividualTextExercise, 100.0));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getGradeScoresForCourse_excludesTutorsEditorsAndInstructors() throws Exception {
        User student2 = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        User tutor1 = userTestRepository.findOneByLogin(TEST_PREFIX + "tutor1").orElseThrow();
        User instructor1 = userTestRepository.findOneByLogin(TEST_PREFIX + "instructor1").orElseThrow();
        User editor1 = userUtilService.addEditorToCourse(TEST_PREFIX + "editor1", course);
        // student2 left the course after taking part: the results are legitimate and must stay in the scores
        userUtilService.unenrollUserFromCourse(student2, course);

        for (User participant : List.of(student2, tutor1, editor1, instructor1)) {
            participationUtilService.createParticipationSubmissionAndResult(idOfIndividualTextExercise, participant, 10.0, 10.0, 80, true);
        }

        CourseGradeInformationDTO gradeInformation = request.get("/api/assessment/courses/" + courseId + "/grade-scores", HttpStatus.OK, CourseGradeInformationDTO.class);

        assertThat(gradeInformation).isNotNull();
        // student1 (individual and team participation) and the former student2 stay, nobody from the teaching staff is returned
        assertThat(gradeInformation.gradeScores()).extracting(CourseGradeScoreDTO::userId).containsOnly(student1.getId(), student2.getId());
        assertThat(gradeInformation.students()).extracting(StudentDTO::id).containsExactlyInAnyOrder(student1.getId(), student2.getId());

        var overview = request.get("/api/assessment/courses/" + courseId + "/grade-scores/overview", HttpStatus.OK, CourseGradeOverviewDTO.class);
        assertThat(overview.gradeScores()).extracting(CourseGradeOverviewDTO.CourseGradeOverviewRowDTO::userId).containsOnly(student1.getId(), student2.getId());
        assertThat(overview.students()).extracting(StudentDTO::id).containsExactlyInAnyOrder(student1.getId(), student2.getId());
    }

    private record CoursePage(List<CourseScoreRowDTO> rows, int total, int page, UUID snapshot, CourseScoreSummaryDTO summary) {
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void courseScorePageWithoutResultsHasAnEmptyDistribution() throws Exception {
        var emptyCourse = lectureUtilService.createEnrolledCourseWithLecture(TEST_PREFIX, true).getCourse();
        var page = request.postWithResponseBody("/api/assessment/courses/" + emptyCourse.getId() + "/grade-scores/page",
                new ScorePageRequestDTO(3, 50, "student.name", true, null, null, null, null, null), CoursePage.class, HttpStatus.OK, null);
        assertThat(page.page()).isZero();
        assertThat(page.total()).isZero();
        assertThat(page.rows()).isNullOrEmpty();
        assertThat(page.summary().includedPoints()).isNullOrEmpty();
        assertThat(page.summary().average().overallPoints()).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void courseScorePageKeepsStatisticsAndPagesBeforeExport() throws Exception {
        var student2 = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        participationUtilService.createParticipationSubmissionAndResult(idOfIndividualTextExercise, student2, 10.0, 10.0, 80, true);
        String url = "/api/assessment/courses/" + courseId + "/grade-scores";
        var first = request.postWithResponseBody(url + "/page", new ScorePageRequestDTO(0, 1, "student.login", true, null, null, null, null, null), CoursePage.class, HttpStatus.OK,
                null);
        assertThat(first.total()).isEqualTo(2);
        assertThat(first.rows()).singleElement().satisfies(row -> assertThat(row.student().id()).isEqualTo(student1.getId()));
        assertThat(first.summary().includedPoints()).hasSize(2).isSorted();
        assertThat(first.summary().totalPoints()).hasSize(2);
        assertThat(first.snapshot()).isNotNull();

        queryInterceptor.startQueryCount();
        var second = request.postWithResponseBody(url + "/page", new ScorePageRequestDTO(1, 1, "student.login", true, null, null, null, null, first.snapshot()), CoursePage.class,
                HttpStatus.OK, null);
        assertThat(second.summary()).isNull();
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.startsWith("select ") && !sql.contains(" from lti_platform_configuration ")).singleElement()
                .satisfies(sql -> assertThat(sql).contains("user_course_role").doesNotContain("password_hash"));
        assertThat(second.snapshot()).isEqualTo(first.snapshot());
        assertThat(second.page()).isOne();
        var row = second.rows().getFirst();
        assertThat(row.student().id()).isEqualTo(student2.getId());
        assertThat(row.participated()).isOne();
        assertThat(row.successful()).isZero();

        var filtered = request.postWithResponseBody(url + "/page",
                new ScorePageRequestDTO(3, 1, "sumPointsPerExerciseType.text", false, " STUDENT2 ", row.score(), row.score(), null, first.snapshot()), CoursePage.class,
                HttpStatus.OK, null);
        assertThat(filtered.page()).isZero();
        assertThat(filtered.total()).isOne();
        assertThat(filtered.rows()).containsExactly(row);
        var empty = request.postWithResponseBody(url + "/page", new ScorePageRequestDTO(0, 50, "overallPoints", true, "student2", row.score() + 1, null, null, first.snapshot()),
                CoursePage.class, HttpStatus.OK, null);
        assertThat(empty.total()).isZero();
        assertThat(empty.rows()).isNullOrEmpty();

        var full = request.get(url + "/overview", HttpStatus.OK, CourseGradeOverviewDTO.class);
        assertThat(full.students()).hasSize(2);
        assertThat(full.studentPoints()).containsEntry(student2.getId(), row.points());
        assertThat(first.summary().average().overallPoints()).isEqualTo((row.points().overallPoints() + first.rows().getFirst().points().overallPoints()) / 2);
        request.postWithoutResponseBody(url + "/page", new ScorePageRequestDTO(0, 101, "student.login", true, null, null, null, null, null), HttpStatus.BAD_REQUEST);
        request.postWithoutResponseBody(url + "/page", new ScorePageRequestDTO(0, 50, "unknown", true, null, null, null, null, null), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getGradeOverviewKeepsRawGradeAndDeductsPointsOnceFromTotals() throws Exception {
        var student = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        participationUtilService.createParticipationSubmissionAndResult(idOfIndividualTextExercise, student, 10.0, 10.0, 80, true);
        var deduction = new PlagiarismCase();
        deduction.setExercise(textExercise);
        deduction.setStudent(student);
        deduction.setVerdict(PlagiarismVerdict.POINT_DEDUCTION);
        deduction.setVerdictPointDeduction(25);
        plagiarismCaseRepository.save(deduction);

        var overview = request.get("/api/assessment/courses/" + courseId + "/grade-scores/overview", HttpStatus.OK, CourseGradeOverviewDTO.class);

        assertThat(overview.gradeScores()).filteredOn(grade -> grade.userId() == student.getId()).extracting(CourseGradeOverviewDTO.CourseGradeOverviewRowDTO::score)
                .containsExactly(80.0);
        var points = overview.studentPoints().get(student.getId());
        double creditedPoints = 0.6 * textExercise.getMaxPoints();
        assertThat(points.overallPoints()).isEqualTo(creditedPoints);
        assertThat(points.pointsByType()).containsEntry(textExercise.getExerciseType(), creditedPoints);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void unratedLateAssessmentDoesNotCountTowardCourseScores() throws Exception {
        var exercise = exerciseRepository.findByIdElseThrow(idOfIndividualTextExercise);
        var dueDate = ZonedDateTime.now().minusHours(1);
        exercise.setDueDate(dueDate);
        exerciseRepository.save(exercise);
        var participation = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student2");
        var submission = participationUtilService.addSubmission(participation, new TextSubmission().submitted(true).submissionDate(dueDate.plusMinutes(10)));
        long studentId = participation.getParticipant().getId();
        String scoresUrl = "/api/assessment/courses/" + courseId + "/grade-scores";
        var beforeAssessment = request.get(scoresUrl, HttpStatus.OK, CourseGradeInformationDTO.class);
        assertThat(beforeAssessment.students()).extracting(StudentDTO::id).doesNotContain(studentId);

        var result = participationUtilService.addResultToSubmission(participation, submission);
        result.setAssessmentType(AssessmentType.MANUAL);
        result.setAssessor(userTestRepository.findOneByLogin(TEST_PREFIX + "tutor1").orElseThrow());
        result.setRated(false);
        result.setScore(60.0);
        result.setCompletionDate(dueDate.plusMinutes(20));
        resultRepository.save(result);

        var afterAssessment = request.get(scoresUrl, HttpStatus.OK, CourseGradeInformationDTO.class);
        assertThat(afterAssessment.students()).extracting(StudentDTO::id).doesNotContain(studentId);
        assertThat(afterAssessment.gradeScores()).noneMatch(grade -> grade.userId() == studentId);
        var overview = request.get(scoresUrl + "/overview", HttpStatus.OK, CourseGradeOverviewDTO.class);
        assertThat(overview.studentPoints()).doesNotContainKey(studentId);
        assertThat(courseScorePageForStudent2().total()).isZero();
        assertThat(student2OverviewPoints()).isZero();
    }

    @ParameterizedTest
    @CsvSource({ "false,false", "true,false", "false,true", "true,true" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void latePracticeSubmissionDoesNotHideAnEarlierGrade(boolean teamExercise, boolean extension) throws Exception {
        var student = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        var exercise = exerciseRepository.findByIdElseThrow(teamExercise ? idOfTeamTextExercise : idOfIndividualTextExercise);
        var due = exercise.getDueDate();
        StudentParticipation participation;
        if (teamExercise) {
            var tutor = userTestRepository.findOneByLogin(TEST_PREFIX + "tutor1").orElseThrow();
            var team = teamUtilService.createTeam(Set.of(student), tutor, exercise, TEST_PREFIX + "team2");
            participation = participationUtilService.addTeamParticipationForExercise(exercise, team.getId());
        }
        else {
            participation = participationUtilService.createAndSaveParticipationForExercise(exercise, student.getLogin());
        }
        if (extension) {
            due = due.plusHours(1);
            participation.setIndividualDueDate(due);
        }

        // Accept the last second of grace. A later practice submission must not displace it.
        var graded = participationUtilService.addSubmission(participation, new TextSubmission().submitted(true).submissionDate(due.plusSeconds(1)));
        // A regrade of this submission replaces its original score, even if the new score is lower.
        participationUtilService.addResultToSubmission(graded, AssessmentType.MANUAL, null, 100.0, true, due.plusMinutes(2));
        participationUtilService.addResultToSubmission(graded, AssessmentType.MANUAL, null, 80.0, true, due.plusMinutes(5));
        var practice = participationUtilService.addSubmission(participation, new TextSubmission().submitted(true).submissionDate(due.plusMinutes(10)));
        participationUtilService.addResultToSubmission(practice, AssessmentType.MANUAL, null, 95.0, false, due.plusMinutes(15));

        assertConsistentCourseScore(student.getId(), exercise.getMaxPoints() * 0.8, 1);
    }

    @ParameterizedTest
    @CsvSource({ "60,50", "50,60" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void twoRatedParticipationsCreditOneExerciseConsistently(int firstScore, int secondScore) throws Exception {
        var student = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        var exercise = exerciseRepository.findByIdElseThrow(idOfIndividualTextExercise);
        var first = participationUtilService.createAndSaveParticipationForExercise(exercise, student.getLogin());
        first.setInitializationState(InitializationState.FINISHED);
        participationUtilService.createSubmissionAndResult(studentParticipationRepository.saveAndFlush(first), firstScore, true);

        var second = new StudentParticipation();
        second.setAttempt(1);
        second.setParticipant(student);
        second.setExercise(exercise);
        second.setInitializationDate(ZonedDateTime.now().minusWeeks(2));
        second.setInitializationState(InitializationState.INITIALIZED);
        participationUtilService.createSubmissionAndResult(studentParticipationRepository.saveAndFlush(second), secondScore, true);

        assertConsistentCourseScore(student.getId(), exercise.getMaxPoints() * 0.6, 2);
    }

    private void assertConsistentCourseScore(long studentId, double credited, int gradedParticipations) throws Exception {
        var scores = request.getList("/api/assessment/courses/" + courseId + "/course-scores", HttpStatus.OK, ScoreDTO.class);
        assertThat(scores).filteredOn(score -> score.studentId() == studentId).extracting(ScoreDTO::pointsAchieved).containsExactly(credited);
        var export = request.get("/api/assessment/courses/" + courseId + "/grade-scores", HttpStatus.OK, CourseGradeInformationDTO.class);
        assertThat(export.studentPoints().get(studentId).overallPoints()).isEqualTo(credited);
        var overview = request.get("/api/assessment/courses/" + courseId + "/grade-scores/overview", HttpStatus.OK, CourseGradeOverviewDTO.class);
        assertThat(overview.gradeScores()).filteredOn(grade -> grade.userId() == studentId).hasSize(gradedParticipations);
        assertThat(overview.studentPoints().get(studentId).overallPoints()).isEqualTo(credited);
        assertThat(studentParticipationRepository.findGradeScoresForAllExercisesForCourseAndStudent(courseId, studentId)).hasSize(gradedParticipations);
        assertThat(courseScorePageForStudent2().rows()).singleElement().satisfies(row -> {
            assertThat(row.participated()).isOne();
            assertThat(row.points().overallPoints()).isEqualTo(credited);
        });
        assertThat(student2OverviewPoints()).isEqualTo(credited);
    }

    private CoursePage courseScorePageForStudent2() throws Exception {
        return request.postWithResponseBody("/api/assessment/courses/" + courseId + "/grade-scores/page",
                new ScorePageRequestDTO(0, 50, "student.login", true, TEST_PREFIX + "student2", null, null, null, null), CoursePage.class, HttpStatus.OK, null);
    }

    private double student2OverviewPoints() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "student2");
        queryInterceptor.startQueryCount();
        var overview = request.get("/api/course/courses/" + courseId + "/exercises-for-overview", HttpStatus.OK, CourseExercisesForOverviewDTO.class);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from participation ") && sql.contains("initialization_state")).hasSize(2);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from course ")).singleElement()
                .satisfies(sql -> assertThat(sql).contains("user_course_role").doesNotContain("password_hash", "course_icon"));
        return overview.totalScores().studentScores().absoluteScore();
    }

    @Test
    @WithMockUser(username = "outside" + TEST_PREFIX, roles = "USER")
    void exerciseOverviewRequiresMembership() throws Exception {
        userUtilService.createAndSaveUser("outside" + TEST_PREFIX);
        request.get("/api/course/courses/" + course.getId() + "/exercises-for-overview", HttpStatus.FORBIDDEN, CourseExercisesForOverviewDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor2", roles = "USER")
    void getAllParticipationsForCourse_noInstructorInCourse() throws Exception {
        request.get("/api/assessment/courses/" + course.getId() + "/grade-scores", HttpStatus.FORBIDDEN, CourseGradeInformationDTO.class);
        request.get("/api/assessment/courses/" + course.getId() + "/grade-scores/overview", HttpStatus.FORBIDDEN, CourseGradeOverviewDTO.class);
        request.postWithoutResponseBody("/api/assessment/courses/" + course.getId() + "/grade-scores/page",
                new ScorePageRequestDTO(0, 50, "student.login", true, null, null, null, null, null), HttpStatus.FORBIDDEN);
    }
}
