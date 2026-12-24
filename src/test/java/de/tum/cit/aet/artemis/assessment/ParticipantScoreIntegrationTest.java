package de.tum.cit.aet.artemis.assessment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.TeamScore;
import de.tum.cit.aet.artemis.assessment.dto.score.CourseScoreRowDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.CourseScoreSummaryDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.OwnExerciseScoreDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.ScoreDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.ScorePageRequestDTO;
import de.tum.cit.aet.artemis.assessment.repository.GradingScaleRepository;
import de.tum.cit.aet.artemis.assessment.repository.ParticipantScoreRepository;
import de.tum.cit.aet.artemis.assessment.repository.ResultGradeRepository;
import de.tum.cit.aet.artemis.assessment.service.ParticipantScoreScheduleService;
import de.tum.cit.aet.artemis.assessment.service.ParticipantScoreService;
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
    private ParticipantScoreRepository participantScoreRepository;

    @Autowired
    private ParticipantScoreService participantScoreService;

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
        ParticipantScoreScheduleService.DEFAULT_WAITING_TIME_FOR_SCHEDULED_TASKS = 200;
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
        var examTextExercise = textExerciseUtilService.createTextExerciseForExam(exam.getExerciseGroups().getFirst());
        long getIdOfIndividualTextExerciseOfExam = examTextExercise.getId();

        programmingExercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(1), course);
        programmingExercise = exerciseRepository.save(programmingExercise);
        course.addExercises(programmingExercise);
        courseRepository.save(course);
        participationUtilService.createParticipationSubmissionAndResult(getIdOfIndividualTextExerciseOfExam, student1, 10.0, 10.0, 50, true);

        participantScoreScheduleService.executeScheduledTasks();
        await().until(participantScoreScheduleService::isIdle);
        await().until(() -> participantScoreRepository.findAllByExercise(textExercise).size() == 1);
        await().until(() -> participantScoreRepository.findAllByExercise(teamExercise).size() == 1);
        await().until(() -> participantScoreRepository.findAllByExercise(examTextExercise).size() == 1);
    }

    @AfterEach
    void tearDown() {
        ParticipantScoreScheduleService.DEFAULT_WAITING_TIME_FOR_SCHEDULED_TASKS = 500;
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
        if (team) {
            assertThat(resultRepository.getResultsOrderedByParticipationIdLegalSubmissionIdResultIdDescForTeam(exerciseId, participation.getTeam().orElseThrow().getId()))
                    .extracting(Result::getId).contains(official.getId()).doesNotContain(preliminary.getId());
            assertThat(resultRepository.getRatedResultsOrderedByParticipationIdLegalSubmissionIdResultIdDescForTeam(exerciseId, participation.getTeam().orElseThrow().getId()))
                    .extracting(Result::getId).contains(official.getId()).doesNotContain(preliminary.getId());
        }
        else {
            assertThat(resultRepository.getResultsOrderedByParticipationIdLegalSubmissionIdResultIdDescForStudent(exerciseId, student1.getId())).extracting(Result::getId)
                    .contains(official.getId()).doesNotContain(preliminary.getId());
            assertThat(resultRepository.getRatedResultsOrderedByParticipationIdLegalSubmissionIdResultIdDescForStudent(exerciseId, student1.getId())).extracting(Result::getId)
                    .contains(official.getId()).doesNotContain(preliminary.getId());
        }

        participantScoreScheduleService.executeScheduledTasks();
        await().until(participantScoreScheduleService::isIdle);
        var participantScore = participantScoreRepository.findAllByExercise(participation.getExercise()).getFirst();
        assertThat(participantScore.getLastScore()).isEqualTo(official.getScore());
        assertThat(participantScore.getLastRatedScore()).isEqualTo(official.getScore());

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
        if (team) {
            var teamId = participation.getTeam().orElseThrow().getId();
            assertThat(resultRepository.getResultsOrderedByParticipationIdLegalSubmissionIdResultIdDescForTeam(exerciseId, teamId)).extracting(Result::getId)
                    .contains(official.getId());
            assertThat(resultRepository.getRatedResultsOrderedByParticipationIdLegalSubmissionIdResultIdDescForTeam(exerciseId, teamId)).extracting(Result::getId)
                    .contains(official.getId());
        }
        else {
            assertThat(resultRepository.getResultsOrderedByParticipationIdLegalSubmissionIdResultIdDescForStudent(exerciseId, student1.getId())).extracting(Result::getId)
                    .contains(official.getId());
            assertThat(resultRepository.getRatedResultsOrderedByParticipationIdLegalSubmissionIdResultIdDescForStudent(exerciseId, student1.getId())).extracting(Result::getId)
                    .contains(official.getId());
        }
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

        await().until(() -> participantScoreScheduleService.isIdle());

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

        var scores = participantScoreService.calculateCourseScores(course);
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

    private record IdsMapValue(long exerciseId, long studentId, double score) {
    }

    /**
     * A student practices a team exercise on their own. The participant of that participation is the student, but the participant scores of a team exercise are keyed by team,
     * so reading the student's id as a team id would update, replace or delete the scores of an unrelated team. Therefore, no participant score update may be scheduled for it,
     * neither when the result is created, nor by the cron job, nor when it is deleted.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void practiceResultOfStudentOnTeamExercise_isNotScheduledForParticipantScores() {
        Exercise teamExercise = exerciseRepository.findById(idOfTeamTextExercise).orElseThrow();
        var teamScoresBefore = participantScoreRepository.findAllByExercise(teamExercise);
        assertThat(teamScoresBefore).hasSize(1);

        StudentParticipation practiceParticipation = participationUtilService.createAndSaveParticipationForExercise(teamExercise, TEST_PREFIX + "student2");
        practiceParticipation.setTestRun(true);
        practiceParticipation = studentParticipationRepository.save(practiceParticipation);

        Result practiceResult = participationUtilService.createSubmissionAndResult(practiceParticipation, 100, true);
        var practiceUser = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        assertThat(resultRepository.findLatestScoresForStudent(Set.of(idOfTeamTextExercise), practiceUser.getId(), false)).isEmpty();
        assertThat(resultRepository.findStudentIdsWithEligibleResults(idOfTeamTextExercise)).containsExactly(student1.getId());
        assertThat(participantScoreScheduleService.isIdle()).as("creating the result of an individual practice participation of a team exercise schedules no score update")
                .isTrue();

        participantScoreScheduleService.executeScheduledTasks();
        assertThat(participantScoreScheduleService.isIdle()).as("the cron job schedules no score update for it either").isTrue();

        resultRepository.deleteById(practiceResult.getId());
        assertThat(participantScoreScheduleService.isIdle()).as("deleting the result schedules no score update").isTrue();

        // a task would stay scheduled for the waiting time of the scheduler, so a window longer than that shows that none was queued and finished unnoticed
        await().during(Duration.ofMillis(3 * ParticipantScoreScheduleService.DEFAULT_WAITING_TIME_FOR_SCHEDULED_TASKS)).atMost(Duration.ofSeconds(10))
                .until(participantScoreScheduleService::isIdle);

        var teamScoresAfter = participantScoreRepository.findAllByExercise(teamExercise);
        assertThat(teamScoresAfter).hasSize(1);
        var scoreBefore = teamScoresBefore.getFirst();
        var scoreAfter = teamScoresAfter.getFirst();
        assertThat(scoreAfter.getId()).isEqualTo(scoreBefore.getId());
        assertThat(scoreAfter.getParticipant().getId()).as("the score still belongs to the team").isEqualTo(scoreBefore.getParticipant().getId());
        assertThat(scoreAfter.getLastRatedScore()).isEqualTo(scoreBefore.getLastRatedScore()).isNotEqualTo(100.0);
        assertThat(scoreAfter.getLastScore()).isEqualTo(scoreBefore.getLastScore()).isNotEqualTo(100.0);
        assertThat(scoreAfter.getLastModifiedDate()).as("the score of the team was not recalculated").isEqualTo(scoreBefore.getLastModifiedDate());
        // The kind of score tells a team's score from a student's. Their participant ids must not be compared: users and teams have separate id sequences, so the id of the
        // student can equal the id of the team by chance, and the team's own score would then look like one created for the student.
        assertThat(participantScoreRepository.findAllByExercise(teamExercise)).as("no score was created for the student, the only score is the team's")
                .allSatisfy(score -> assertThat(score).isInstanceOf(TeamScore.class));
    }

    /**
     * Deleting a result through the service takes a second route when its feedbacks are not loaded: the result is removed with JPQL, which bypasses the listener, so the service
     * schedules the score update itself and has to apply the same rule.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletePracticeResultOfStudentOnTeamExerciseThroughTheService_isNotScheduledForParticipantScores() {
        Exercise teamExercise = exerciseRepository.findById(idOfTeamTextExercise).orElseThrow();
        var teamScoresBefore = participantScoreRepository.findAllByExercise(teamExercise);
        assertThat(teamScoresBefore).hasSize(1);

        StudentParticipation practiceParticipation = participationUtilService.createAndSaveParticipationForExercise(teamExercise, TEST_PREFIX + "student2");
        practiceParticipation.setTestRun(true);
        practiceParticipation = studentParticipationRepository.save(practiceParticipation);
        Result practiceResult = participationUtilService.createSubmissionAndResult(practiceParticipation, 100, true);
        assertThat(participantScoreScheduleService.isIdle()).isTrue();

        // read it again so that its feedbacks are an uninitialized lazy collection
        Result resultWithoutFeedbacks = resultRepository.findById(practiceResult.getId()).orElseThrow();
        resultService.deleteResult(resultWithoutFeedbacks, true);

        assertThat(resultRepository.findById(practiceResult.getId())).isEmpty();
        assertThat(participantScoreScheduleService.isIdle()).as("deleting the result schedules no score update").isTrue();
        var teamScoresAfter = participantScoreRepository.findAllByExercise(teamExercise);
        assertThat(teamScoresAfter).hasSize(1);
        assertThat(teamScoresAfter.getFirst().getId()).isEqualTo(teamScoresBefore.getFirst().getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void practiceResultOfStudentOnIndividualExercise_isStillScheduledForParticipantScores() {
        Exercise individualExercise = exerciseRepository.findById(idOfIndividualTextExercise).orElseThrow();
        StudentParticipation practiceParticipation = participationUtilService.createAndSaveParticipationForExercise(individualExercise, TEST_PREFIX + "student2");
        practiceParticipation.setTestRun(true);
        practiceParticipation = studentParticipationRepository.save(practiceParticipation);

        participationUtilService.createSubmissionAndResult(practiceParticipation, 100, true);

        assertThat(participantScoreScheduleService.isIdle()).as("an individual exercise keeps scheduling the score update for practice results").isFalse();
        await().until(participantScoreScheduleService::isIdle);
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

        var second = request.postWithResponseBody(url + "/page", new ScorePageRequestDTO(1, 1, "student.login", true, null, null, null, null, first.snapshot()), CoursePage.class,
                HttpStatus.OK, null);
        assertThat(second.summary()).isNull();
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

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void twoRatedParticipationsCreditOneExerciseConsistently() throws Exception {
        var student = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        var exercise = exerciseRepository.findByIdElseThrow(idOfIndividualTextExercise);
        var first = participationUtilService.createAndSaveParticipationForExercise(exercise, student.getLogin());
        first.setInitializationState(InitializationState.FINISHED);
        participationUtilService.createSubmissionAndResult(studentParticipationRepository.saveAndFlush(first), 60, true);

        var second = new StudentParticipation();
        second.setParticipant(student);
        second.setExercise(exercise);
        second.setInitializationDate(ZonedDateTime.now().minusWeeks(2));
        second.setInitializationState(InitializationState.INITIALIZED);
        participationUtilService.createSubmissionAndResult(studentParticipationRepository.saveAndFlush(second), 50, true);

        double credited = exercise.getMaxPoints() * 0.6;
        var overview = request.get("/api/assessment/courses/" + courseId + "/grade-scores/overview", HttpStatus.OK, CourseGradeOverviewDTO.class);
        assertThat(overview.gradeScores()).filteredOn(grade -> grade.userId() == student.getId().longValue()).hasSize(2);
        assertThat(overview.studentPoints().get(student.getId()).overallPoints()).isEqualTo(credited);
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
        var overview = request.get("/api/course/courses/" + courseId + "/exercises-for-overview", HttpStatus.OK, CourseExercisesForOverviewDTO.class);
        return overview.totalScores().studentScores().absoluteScore();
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
