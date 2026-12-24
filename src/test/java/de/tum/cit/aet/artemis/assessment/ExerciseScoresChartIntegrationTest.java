package de.tum.cit.aet.artemis.assessment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.repository.ParticipantScoreRepository;
import de.tum.cit.aet.artemis.assessment.service.ParticipantScoreScheduleService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.dto.ExercisePeerComparisonDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExercisePeerScoreDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseScoresDTO;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.exercise.team.TeamUtilService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class ExerciseScoresChartIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "exercisescoreschart";

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private TeamUtilService teamUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private StudentParticipationTestRepository studentParticipationTestRepository;

    private Long idOfCourse;

    private Long idOfIndividualTextExercise;

    private Long idOfIndividualTextExerciseWithoutParticipants;

    private Long idOfTeamTextExercise;

    @Autowired
    private TeamRepository teamRepository;

    @Autowired
    private ParticipantScoreRepository participantScoreRepository;

    @BeforeEach
    void setupTestScenario() {
        ParticipantScoreScheduleService.DEFAULT_WAITING_TIME_FOR_SCHEDULED_TASKS = 50;
        ZonedDateTime pastTimestamp = ZonedDateTime.now().minusDays(5);
        userUtilService.addUsers(TEST_PREFIX, 3, 2, 0, 0);
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        idOfCourse = course.getId();
        TextExercise textExercise = textExerciseUtilService.createIndividualTextExercise(course, pastTimestamp, pastTimestamp, pastTimestamp);
        idOfIndividualTextExercise = textExercise.getId();
        TextExercise exerciseWithoutParticipants = textExerciseUtilService.createIndividualTextExercise(course, pastTimestamp, pastTimestamp, pastTimestamp);
        idOfIndividualTextExerciseWithoutParticipants = exerciseWithoutParticipants.getId();

        Exercise teamExercise = textExerciseUtilService.createTeamTextExercise(course, pastTimestamp, pastTimestamp, pastTimestamp);
        idOfTeamTextExercise = teamExercise.getId();
        User student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        User tutor1 = userTestRepository.findOneByLogin(TEST_PREFIX + "tutor1").orElseThrow();
        Long idOfTeam1 = teamUtilService.createTeam(Set.of(student1), tutor1, teamExercise, TEST_PREFIX + "team1").getId();
        User student2 = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        User student3 = userTestRepository.findOneByLogin(TEST_PREFIX + "student3").orElseThrow();
        User tutor2 = userTestRepository.findOneByLogin(TEST_PREFIX + "tutor2").orElseThrow();
        Long idOfTeam2 = teamUtilService.createTeam(Set.of(student2, student3), tutor2, teamExercise, TEST_PREFIX + "team2").getId();

        // Creating result for student1
        participationUtilService.createParticipationSubmissionAndResult(idOfIndividualTextExercise, student1, 10.0, 10.0, 50, true);
        // Creating result for team1
        Team team1 = teamRepository.findById(idOfTeam1).orElseThrow();
        participationUtilService.createParticipationSubmissionAndResult(idOfTeamTextExercise, team1, 10.0, 10.0, 50, true);
        // Creating result for student2
        participationUtilService.createParticipationSubmissionAndResult(idOfIndividualTextExercise, student2, 10.0, 10.0, 40, true);
        // Creating result for student3
        participationUtilService.createParticipationSubmissionAndResult(idOfIndividualTextExercise, student3, 10.0, 10.0, 30, true);
        // Creating result for team2
        Team team2 = teamRepository.findById(idOfTeam2).orElseThrow();
        participationUtilService.createParticipationSubmissionAndResult(idOfTeamTextExercise, team2, 10.0, 10.0, 90, true);

        participantScoreScheduleService.executeScheduledTasks();
        await().until(participantScoreScheduleService::isIdle);
        await().until(() -> participantScoreRepository.findAllByExercise(textExercise).size() == 3);
        await().until(() -> participantScoreRepository.findAllByExercise(teamExercise).size() == 2);
    }

    @AfterEach
    void tearDown() {
        ParticipantScoreScheduleService.DEFAULT_WAITING_TIME_FOR_SCHEDULED_TASKS = 500;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getCourseExerciseScores_asStudent_shouldReturnCorrectIndividualAverageAndMaxScores() throws Exception {
        List<ExerciseScoresDTO> exerciseScores = request.getList(getEndpointUrl(idOfCourse), HttpStatus.OK, ExerciseScoresDTO.class);
        assertThat(exerciseScores).hasSize(3);
        ExerciseScoresDTO individualTextExercise = exerciseScores.stream().filter(exerciseScoresDTO -> exerciseScoresDTO.exerciseId() == idOfIndividualTextExercise).findFirst()
                .orElseThrow();
        ExerciseScoresDTO teamTextExercise = exerciseScores.stream().filter(exerciseScoresDTO -> exerciseScoresDTO.exerciseId() == idOfTeamTextExercise).findFirst().orElseThrow();
        ExerciseScoresDTO individualTextExerciseWithoutParticipants = exerciseScores.stream()
                .filter(exerciseScoresDTO -> exerciseScoresDTO.exerciseId() == idOfIndividualTextExerciseWithoutParticipants).findFirst().orElseThrow();

        assertThat(individualTextExercise.scoreOfStudent()).isEqualTo(50.0);
        assertThat(individualTextExercise.averageScoreAchieved()).isEqualTo(40.0);
        assertThat(individualTextExercise.maxScoreAchieved()).isEqualTo(50);

        assertThat(teamTextExercise.scoreOfStudent()).isEqualTo(50.0);
        assertThat(teamTextExercise.averageScoreAchieved()).isEqualTo(70.0);
        assertThat(teamTextExercise.maxScoreAchieved()).isEqualTo(90.0);

        assertThat(individualTextExerciseWithoutParticipants.scoreOfStudent()).isZero();
        assertThat(individualTextExerciseWithoutParticipants.averageScoreAchieved()).isZero();
        assertThat(individualTextExerciseWithoutParticipants.maxScoreAchieved()).isZero();
    }

    private String getEndpointUrl(long courseId) {
        return "/api/exercise/courses/%d/charts/exercise-scores".formatted(courseId);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void ownComparisonScoresFollowRatedResultsBeforeScoreMaintenance() throws Exception {
        participantScoreScheduleService.shutdown();
        var student = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        var participation = participationUtilService.createAndSaveParticipationForExercise(exerciseRepository.findById(idOfIndividualTextExercise).orElseThrow(),
                student.getLogin());
        participationUtilService.createSubmissionAndResult(participation, 75, true);
        participationUtilService.createSubmissionAndResult(participation, 90, false);

        var response = request.get("/api/exercise/courses/" + idOfCourse + "/charts/peer-comparison", HttpStatus.OK, ExercisePeerComparisonDTO.class);
        assertThat(response.exercises().stream().filter(score -> score.exerciseId() == idOfIndividualTextExercise).findFirst().orElseThrow().ownScore()).isEqualTo(75D);
        assertThat(response.exercises().stream().filter(score -> score.exerciseId() == idOfTeamTextExercise).findFirst().orElseThrow().ownScore()).isEqualTo(50D);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void similarComparisonDoesNotSubstituteTheCourseAverageForASmallCohort() throws Exception {
        var response = request.get("/api/exercise/courses/" + idOfCourse + "/charts/peer-comparison", HttpStatus.OK, ExercisePeerComparisonDTO.class);
        assertThat(response.peerCount()).isZero();
        assertThat(response.exercises()).hasSize(3).allSatisfy(score -> assertThat(score.peerAverage()).isNull());
        assertThat(response.exercises().stream().filter(score -> score.exerciseId() == idOfIndividualTextExerciseWithoutParticipants).findFirst().orElseThrow().ownScore())
                .isNull();
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void comparisonWaitsUntilAllIndividualDeadlinesHavePassed(boolean hasAssessmentDueDate) throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        ZonedDateTime past = ZonedDateTime.now().minusDays(5);
        TextExercise exercise = textExerciseUtilService.createIndividualTextExercise(course, past, past, hasAssessmentDueDate ? past : null);
        var participation = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student2");
        participation.setIndividualDueDate(ZonedDateTime.now().plusDays(1));
        studentParticipationTestRepository.saveAndFlush(participation);
        String endpoint = "/api/exercise/courses/" + course.getId() + "/charts/peer-comparison";
        var beforeDeadline = request.get(endpoint, HttpStatus.OK, ExercisePeerComparisonDTO.class);
        assertThat(beforeDeadline.exercises()).isNullOrEmpty();

        participation.setIndividualDueDate(ZonedDateTime.now().minusDays(1));
        studentParticipationTestRepository.saveAndFlush(participation);
        var afterDeadline = request.get(endpoint, HttpStatus.OK, ExercisePeerComparisonDTO.class);
        assertThat(afterDeadline.exercises()).singleElement().satisfies(score -> {
            assertThat(score.exerciseId()).isEqualTo(exercise.getId());
            assertThat(score.ownScore()).isNull();
            assertThat(score.peerAverage()).isNull();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void comparisonWaitsForTheAssessmentDeadlineAfterSubmissionExtensionsEnd() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        ZonedDateTime past = ZonedDateTime.now().minusDays(5);
        TextExercise exercise = textExerciseUtilService.createIndividualTextExercise(course, past, past, ZonedDateTime.now().plusDays(1));
        var participation = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student2");
        participation.setIndividualDueDate(ZonedDateTime.now().minusDays(1));
        studentParticipationTestRepository.saveAndFlush(participation);

        var response = request.get("/api/exercise/courses/" + course.getId() + "/charts/peer-comparison", HttpStatus.OK, ExercisePeerComparisonDTO.class);

        assertThat(response.exercises()).isNullOrEmpty();
        assertThat(response.groupCount()).isZero();
        assertThat(response.peerCount()).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void comparisonDoesNotLetAnEarlierExtensionShortenTheCourseDeadline() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        ZonedDateTime past = ZonedDateTime.now().minusDays(5);
        TextExercise exercise = textExerciseUtilService.createIndividualTextExercise(course, past, ZonedDateTime.now().plusDays(1), past);
        var participation = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student2");
        participation.setIndividualDueDate(ZonedDateTime.now().minusDays(1));
        studentParticipationTestRepository.saveAndFlush(participation);

        var response = request.get("/api/exercise/courses/" + course.getId() + "/charts/peer-comparison", HttpStatus.OK, ExercisePeerComparisonDTO.class);

        assertThat(response.exercises()).isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void comparisonIncludesAssessmentOnlyExercisesButExcludesUndatedExercises() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        ZonedDateTime past = ZonedDateTime.now().minusDays(5);
        TextExercise assessmentOnly = textExerciseUtilService.createIndividualTextExercise(course, past, null, past);
        textExerciseUtilService.createIndividualTextExercise(course, past, null, null);

        var response = request.get("/api/exercise/courses/" + course.getId() + "/charts/peer-comparison", HttpStatus.OK, ExercisePeerComparisonDTO.class);

        assertThat(response.exercises()).singleElement().satisfies(score -> {
            assertThat(score.exerciseId()).isEqualTo(assessmentOnly.getId());
            assertThat(score.ownScore()).isNull();
            assertThat(score.peerAverage()).isNull();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void comparisonPagesFinishedExercisesWithTiedDeadlinesAndSearchesHistory() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        var endpoint = "/api/exercise/courses/" + course.getId() + "/charts/peer-comparison";
        var old = ZonedDateTime.now().minusMonths(1);
        var ids = new ArrayList<Long>();
        for (int i = 0; i < 7; i++) {
            var exercise = textExerciseUtilService.createIndividualTextExercise(course, old, old, old);
            exercise.setTitle(i == 0 ? "Loop_1" : "Loop " + i);
            ids.add(exerciseRepository.save(exercise).getId());
        }
        var first = request.get(endpoint, HttpStatus.OK, ExercisePeerComparisonDTO.class);
        assertThat(first.hasMore()).isTrue();
        assertThat(first.exercises()).extracting(ExercisePeerScoreDTO::exerciseId).containsExactlyElementsOf(ids.reversed().subList(0, 5));

        var attemptedOverride = request.get(endpoint + "?paged=false&size=1000", HttpStatus.OK, ExercisePeerComparisonDTO.class);
        assertThat(attemptedOverride).isEqualTo(first);

        var cursor = first.exercises().getLast();
        var params = new LinkedMultiValueMap<String, String>();
        params.set("before", cursor.deadline().toInstant().toString());
        params.set("beforeId", Long.toString(cursor.exerciseId()));
        var second = request.get(endpoint, HttpStatus.OK, ExercisePeerComparisonDTO.class, params);
        assertThat(second.hasMore()).isFalse();
        assertThat(second.exercises()).extracting(ExercisePeerScoreDTO::exerciseId).containsExactly(ids.get(1), ids.getFirst());

        var yesterday = ZonedDateTime.now().minusDays(1);
        var latest = textExerciseUtilService.createIndividualTextExercise(course, old, yesterday, null);
        var recent = request.get(endpoint, HttpStatus.OK, ExercisePeerComparisonDTO.class);
        assertThat(recent.exercises()).extracting(ExercisePeerScoreDTO::exerciseId).containsExactly(latest.getId());
        assertThat(recent.hasMore()).isTrue();

        params.clear();
        params.set("search", "lOoP_");
        params.set("type", "text");
        var search = request.get(endpoint, HttpStatus.OK, ExercisePeerComparisonDTO.class, params);
        assertThat(search.exercises()).extracting(ExercisePeerScoreDTO::exerciseId).containsExactly(ids.getFirst());
        params.set("type", "quiz");
        assertThat(request.get(endpoint, HttpStatus.OK, ExercisePeerComparisonDTO.class, params).exercises()).isNullOrEmpty();

        params.clear();
        params.set("excludedIds", latest.getId() + "," + ids.getLast());
        var filtered = request.get(endpoint, HttpStatus.OK, ExercisePeerComparisonDTO.class, params);
        assertThat(filtered.exercises()).extracting(ExercisePeerScoreDTO::exerciseId).containsExactlyElementsOf(ids.reversed().subList(1, 6));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void comparisonRejectsMalformedFiltersAndIncompleteCursors() throws Exception {
        var endpoint = "/api/exercise/courses/" + idOfCourse + "/charts/peer-comparison";
        var params = new LinkedMultiValueMap<String, String>();
        params.set("excludedIds", "1,,2");
        request.get(endpoint, HttpStatus.BAD_REQUEST, ExercisePeerComparisonDTO.class, params);
        params.clear();
        params.set("beforeId", "7");
        request.get(endpoint, HttpStatus.BAD_REQUEST, ExercisePeerComparisonDTO.class, params);
        params.clear();
        params.set("before", ZonedDateTime.now().toInstant().toString());
        request.get(endpoint, HttpStatus.BAD_REQUEST, ExercisePeerComparisonDTO.class, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "cohortstudent1", roles = "USER")
    void similarComparisonKeepsTheReferenceGroupStableAcrossFiltersAndSkipsSingleExerciseGroups() throws Exception {
        participantScoreScheduleService.shutdown();
        String prefix = TEST_PREFIX + "cohort";
        userUtilService.addUsers(prefix, 44, 0, 0, 0);
        Course course = courseUtilService.createEnrolledCourse(prefix);
        var endpoint = "/api/exercise/courses/" + course.getId() + "/charts/peer-comparison";
        var past = ZonedDateTime.now().minusDays(5);
        var older = past.minusMonths(1);
        var first = textExerciseUtilService.createIndividualTextExercise(course, past, past, past);
        var second = textExerciseUtilService.createIndividualTextExercise(course, past, past, past);
        var previous = textExerciseUtilService.createIndividualTextExercise(course, older, older, older);
        first.setTitle("Shared first");
        previous.setTitle("Shared earlier");
        second.setTitle("Different title");
        exerciseRepository.saveAll(List.of(first, previous, second));
        for (int i = 1; i <= 44; i++) {
            User student = userTestRepository.findOneByLogin(prefix + "student" + i).orElseThrow();
            participationUtilService.createParticipationSubmissionAndResult(first.getId(), student, 10D, 10D, i == 1 ? 0 : 49 + i, true);
            participationUtilService.createParticipationSubmissionAndResult(second.getId(), student, 10D, 10D, 50, true);
            // The older exercise cancels the first one's ordering if the server accidentally groups over the entire course.
            participationUtilService.createParticipationSubmissionAndResult(previous.getId(), student, 10D, 10D, i == 1 ? 0 : 51 - i, true);
        }
        // A delayed scheduler startup can materialize scores while the cohort is being created.
        // Establish the missing-score fixture explicitly for this exercise before recording the chart queries.
        await().until(participantScoreScheduleService::isIdle);
        participantScoreRepository.deleteAllInBatch(participantScoreRepository.findAllByExercise(first));
        assertThat(participantScoreRepository.findAllByExercise(first)).isEmpty();
        queryInterceptor.startQueryCount();
        var response = request.get(endpoint, HttpStatus.OK, ExercisePeerComparisonDTO.class);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains("participant_score")).filteredOn(sql -> sql.contains("join result ")).hasSize(3);
        assertThat(response.groupCount()).isEqualTo(4);
        assertThat(response.peerCount()).isEqualTo(10);
        assertThat(response.exercises()).hasSize(2).filteredOn(score -> score.exerciseId() == first.getId()).singleElement().satisfies(score -> {
            assertThat(score.ownScore()).isEqualTo(0D);
            assertThat(score.peerAverage()).isEqualTo(55.5D);
            assertThat(score.peerCount()).isEqualTo(10);
        });
        var params = new LinkedMultiValueMap<String, String>();
        // Search exchanges the second exercise for one whose results cancel the original ordering.
        // It must not change who contributes to the first exercise's aggregate.
        params.set("search", "Shared");
        var filtered = request.get(endpoint, HttpStatus.OK, ExercisePeerComparisonDTO.class, params);
        assertThat(filtered.exercises()).extracting(ExercisePeerScoreDTO::exerciseId).containsExactly(first.getId(), previous.getId());
        assertThat(filtered.exercises().getFirst().peerAverage()).isEqualTo(55.5D);
        assertThat(filtered.exercises().getFirst().peerCount()).isEqualTo(10);
        params.clear();
        params.set("excludedIds", second.getId().toString());
        queryInterceptor.startQueryCount();
        var single = request.get(endpoint, HttpStatus.OK, ExercisePeerComparisonDTO.class, params);
        assertThat(single.groupCount()).isZero();
        assertThat(single.exercises()).singleElement().satisfies(score -> {
            assertThat(score.ownScore()).isZero();
            assertThat(score.peerAverage()).isNull();
        });
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains("join result ")).hasSize(1);

        verifyPeerGroupAcrossPages(course, prefix, endpoint, past, first, second, previous);
    }

    private void verifyPeerGroupAcrossPages(Course course, String prefix, String endpoint, ZonedDateTime past, TextExercise first, TextExercise second, TextExercise previous)
            throws Exception {
        var earlier = past.minusHours(1);
        var sixth = textExerciseUtilService.createIndividualTextExercise(course, earlier, earlier, earlier);
        var sparse = textExerciseUtilService.createIndividualTextExercise(course, earlier, earlier, earlier);
        var fourth = textExerciseUtilService.createIndividualTextExercise(course, earlier, earlier, earlier);
        var third = textExerciseUtilService.createIndividualTextExercise(course, earlier, earlier, earlier);
        for (int i = 1; i <= 44; i++) {
            User student = userTestRepository.findOneByLogin(prefix + "student" + i).orElseThrow();
            // The sixth recent exercise cancels the ordering on the first. Including it would collapse the groups.
            participationUtilService.createParticipationSubmissionAndResult(sixth.getId(), student, 10D, 10D, i == 1 ? 0 : 51 - i, true);
            if (i <= 10) {
                participationUtilService.createParticipationSubmissionAndResult(sparse.getId(), student, 10D, 10D, 50, true);
            }
        }

        var newest = request.get(endpoint, HttpStatus.OK, ExercisePeerComparisonDTO.class);
        assertThat(newest.exercises()).extracting(ExercisePeerScoreDTO::exerciseId).containsExactly(second.getId(), first.getId(), third.getId(), fourth.getId(), sparse.getId());
        var reference = newest.exercises().get(1);
        assertThat(reference.peerAverage()).isEqualTo(55.5D);
        assertThat(reference.peerCount()).isEqualTo(10);
        var cursor = newest.exercises().getLast();
        // Nine of the ten peers have a score on this exercise.
        assertThat(cursor.ownScore()).isEqualTo(50D);
        assertThat(cursor.peerAverage()).isNull();
        assertThat(cursor.peerCount()).isZero();

        var params = new LinkedMultiValueMap<String, String>();
        params.set("before", cursor.deadline().toInstant().toString());
        params.set("beforeId", Long.toString(cursor.exerciseId()));
        var page = request.get(endpoint, HttpStatus.OK, ExercisePeerComparisonDTO.class, params);
        assertThat(page.exercises()).extracting(ExercisePeerScoreDTO::exerciseId).containsExactly(sixth.getId(), previous.getId());
        assertThat(page.exercises()).allSatisfy(score -> {
            assertThat(score.peerAverage()).isEqualTo(44.5D);
            assertThat(score.peerCount()).isEqualTo(10);
        });

        params.clear();
        params.set("excludedIds", second.getId().toString());
        var excluded = request.get(endpoint, HttpStatus.OK, ExercisePeerComparisonDTO.class, params);
        assertThat(excluded.exercises()).extracting(ExercisePeerScoreDTO::exerciseId).containsExactly(first.getId(), third.getId(), fourth.getId(), sparse.getId(), sixth.getId());
        assertThat(excluded.exercises().getFirst()).isEqualTo(reference);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void similarComparisonRejectsUnenrolledStudents() throws Exception {
        Course otherCourse = courseUtilService.createCourse();
        request.get("/api/exercise/courses/" + otherCourse.getId() + "/charts/peer-comparison", HttpStatus.FORBIDDEN, ExercisePeerComparisonDTO.class);
    }

    @Test
    void groupAndPeerAveragesUseTheLatestRatedResultAndCountIndependentTeams() {
        participantScoreScheduleService.shutdown();
        var first = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        var second = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        var third = userTestRepository.findOneByLogin(TEST_PREFIX + "student3").orElseThrow();
        var tutor = userTestRepository.findOneByLogin(TEST_PREFIX + "tutor1").orElseThrow();
        var exercise = exerciseRepository.findById(idOfIndividualTextExercise).orElseThrow();
        var participation = participationUtilService.createAndSaveParticipationForExercise(exercise, second.getLogin());
        participationUtilService.createSubmissionAndResult(participation, 70, true);
        participationUtilService.createSubmissionAndResult(participation, 100, false);
        participationUtilService.createParticipationSubmissionAndResult(idOfIndividualTextExercise, tutor, 10.0, 10.0, 99, true);

        var exercises = Set.of(idOfIndividualTextExercise, idOfTeamTextExercise);
        var students = resultRepository.findStudentAveragesForComparison(idOfCourse, exercises);
        assertThat(students).extracting(row -> row.studentId()).containsExactlyInAnyOrder(first.getId(), second.getId(), third.getId());
        assertThat(students).filteredOn(row -> row.studentId() == second.getId()).singleElement().satisfies(row -> {
            assertThat(row.scoreSum()).isEqualTo(160);
            assertThat(row.scoreCount()).isEqualTo(2);
        });
        var averages = resultRepository.findPeerExerciseAverages(exercises, Set.of(second.getId(), third.getId()), first.getId());
        assertThat(averages).hasSize(2);
        assertThat(averages).filteredOn(row -> row.exerciseId() == idOfIndividualTextExercise).singleElement().satisfies(row -> {
            assertThat(row.average()).isEqualTo(50);
            assertThat(row.participantCount()).isEqualTo(2);
        });
        assertThat(averages).filteredOn(row -> row.exerciseId() == idOfTeamTextExercise).singleElement().satisfies(row -> {
            assertThat(row.average()).isEqualTo(90);
            assertThat(row.participantCount()).isEqualTo(1);
        });
    }

    @Test
    void peerTeamAggregatesExcludeTheRequestersOwnTeamAndCountTeamsIndependently() {
        User requester = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        User sharedTeammate = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        User otherPeer = userTestRepository.findOneByLogin(TEST_PREFIX + "student3").orElseThrow();
        var teams = teamRepository.findAllByExerciseIdWithEagerStudents(idOfTeamTextExercise);
        Team ownTeam = teams.stream().filter(team -> team.getStudents().contains(requester)).findFirst().orElseThrow();
        Team otherTeam = teams.stream().filter(team -> !team.getId().equals(ownTeam.getId())).findFirst().orElseThrow();
        otherTeam.getStudents().remove(sharedTeammate);
        teamRepository.save(otherTeam);
        ownTeam.getStudents().add(sharedTeammate);
        teamRepository.save(ownTeam);
        var averages = resultRepository.findPeerExerciseAverages(Set.of(idOfTeamTextExercise), Set.of(sharedTeammate.getId(), otherPeer.getId()), requester.getId());
        assertThat(averages).singleElement().satisfies(average -> {
            assertThat(average.average()).isEqualTo(90D);
            assertThat(average.participantCount()).isEqualTo(1);
        });
    }
}
