package de.tum.cit.aet.artemis.atlas.competency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;

import java.time.Clock;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.atlas.api.CompetencyRepositoryApi;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyLectureUnitLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyProgress;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyRelation;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.domain.competency.RelationType;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyContributionDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyImportOptionsDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyImportResponseDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyProgressDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyRelationDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyWithTailRelationDTO;
import de.tum.cit.aet.artemis.atlas.dto.CourseCompetencyProgressDTO;
import de.tum.cit.aet.artemis.atlas.dto.CourseCompetencyResponseDTO;
import de.tum.cit.aet.artemis.atlas.dto.UpdateCourseCompetencyRelationDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryProgressDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryResultDTO;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyRefreshCursorRepository;
import de.tum.cit.aet.artemis.atlas.service.competency.CompetencyProgressScheduler;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participant;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.TeamInputDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamResponseDTO;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.notification.service.notifications.SingleUserNotificationService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

class CourseCompetencyIntegrationTest extends AbstractCompetencyPrerequisiteIntegrationTest {

    @Autowired
    private CompetencyRepositoryApi competencyRepositoryApi;

    @Autowired
    private ResultTestRepository resultDates;

    @Autowired
    private ResultService resultService;

    @Autowired
    private CompetencyProgressScheduler progressScheduler;

    @Autowired
    private CompetencyRefreshCursorRepository cursors;

    @Autowired
    private SingleUserNotificationService singleUserNotificationService;

    private static final String TEST_PREFIX = "coursecompetency";

    /** Student/instructor not enrolled in either test course; exercises the wrong-course branches. */
    private static final String OTHER_PREFIX = TEST_PREFIX + "other";

    @BeforeEach
    void setupTestScenario() {
        super.setupTestScenario(TEST_PREFIX, OTHER_PREFIX, course -> competencyUtilService.createCompetency(course, "penguin"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void replacingATeamMemberMovesProgressWithoutAnotherResult() throws Exception {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var replacement = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        var exercise = textExerciseUtilService.createTeamTextExercise(course, null, null, null);
        var team = teamUtilService.createTeam(Set.of(student), userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"), exercise, "newteam");
        participationUtilService.createParticipationSubmissionAndResult(exercise.getId(), team, 10.0, 10.0, 80, true);
        var competency = competencyUtilService.createCompetencyWithExercise(course, exercise);
        competencyProgressService.updateProgressByLearningObjectSync(exercise, Set.of(student));
        assertThat(competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(competency.getId(), student.getId()).getProgress()).isEqualTo(80);

        team.setStudents(Set.of(replacement));
        request.putWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/teams/" + team.getId(), TeamInputDTO.of(team), TeamResponseDTO.class, HttpStatus.OK);

        await().untilAsserted(() -> {
            assertThat(competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(competency.getId(), student.getId()).getProgress()).isZero();
            // The async refresh commits the original member's update before inserting the replacement's row.
            assertThat(competencyProgressRepository.findByCompetencyIdAndUserId(competency.getId(), replacement.getId()).map(CompetencyProgress::getProgress)).contains(80.0);
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void resolvingExerciseLinksLoadsTheCourseInTheSameQueryForEachType() {
        var competency = competencyUtilService.createCompetency(course);
        var prerequisite = prerequisiteUtilService.createPrerequisite(course);

        var single = assertThatDb(() -> competencyRepositoryApi.resolveCompetencies(Set.of(competency.getId()))).hasBeenCalledTimes(1);
        assertThat(single).containsOnlyKeys(competency.getId());
        var mixed = assertThatDb(() -> competencyRepositoryApi.resolveCompetencies(Set.of(competency.getId(), prerequisite.getId()))).hasBeenCalledTimes(2);
        assertThat(mixed).containsOnlyKeys(competency.getId(), prerequisite.getId());
        assertThat(mixed.values()).allSatisfy(link -> assertThat(link.getCourse().getTitle()).isEqualTo(course.getTitle()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void linkingExerciseRefreshesExistingUsersAndIncludesStudentsWithoutStoredScores() {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var other = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        var exercise = textExerciseUtilService.createIndividualTextExercise(course, null, null, null);
        var participation = participationUtilService.createAndSaveParticipationForExercise(exercise, student.getLogin());
        participationUtilService.createSubmissionAndResult(participation, 80, false);
        var first = competencyUtilService.createCompetency(course);
        var second = competencyUtilService.createCompetency(course);
        competencyProgressUtilService.createCompetencyProgress(first, other, 100, 1);
        var links = Set.of(new CompetencyExerciseLink(first, exercise, 1), new CompetencyExerciseLink(second, exercise, 1));
        competencyExerciseLinkRepository.saveAll(links);
        exercise.setCompetencyLinks(links);

        competencyProgressService.updateProgressForUpdatedLearningObjectAsyncWithOriginalCompetencyIds(Set.of(), exercise);

        await().untilAsserted(() -> {
            assertThat(competencyProgressRepository.findUserIdsWithProgressByCompetencyId(first.getId())).containsExactlyInAnyOrder(student.getId(), other.getId());
            assertThat(competencyProgressRepository.findUserIdsWithProgressByCompetencyId(second.getId())).containsExactly(student.getId());
            assertThat(competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(second.getId(), student.getId()).getProgress()).isEqualTo(80);
            assertThat(competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(first.getId(), other.getId()).getProgress()).isZero();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void batchRefreshReusesInputsAndPreservesUnchangedProgressDates() {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var other = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        var exercise = textExerciseUtilService.createIndividualTextExercise(course, null, null, null);
        var participation = participationUtilService.createAndSaveParticipationForExercise(exercise, student.getLogin());
        participationUtilService.createSubmissionAndResult(participation, 80, false);
        var competency = competencyUtilService.createCompetency(course);
        competencyExerciseLinkRepository.save(new CompetencyExerciseLink(competency, exercise, 1));

        queryInterceptor.startQueryCount();
        competencyProgressService.updateProgressByLearningObjectSync(exercise, Set.of(student, other));
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains("join result ")).hasSize(1);
        var first = competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(competency.getId(), student.getId());
        assertThat(first.getProgress()).isEqualTo(80);
        assertThat(competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(competency.getId(), other.getId()).getProgress()).isZero();

        queryInterceptor.startQueryCount();
        competencyProgressService.updateProgressByLearningObjectSync(exercise, Set.of(student, other));
        assertThat(queryInterceptor.getStatements()).anyMatch(sql -> sql.contains("from competency_user "))
                .noneMatch(sql -> sql.contains("for update") || sql.contains("for no key update") || sql.contains("for share") || sql.contains("for key share"));
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.startsWith("update competency_user ") || sql.startsWith("insert into competency_user "));
        var second = competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(competency.getId(), student.getId());
        assertThat(second.getLastModifiedDate()).isEqualTo(first.getLastModifiedDate());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void pathLoadsSharedAttemptsOnceAndVerifiesInsertedExerciseLinksInSixReads() {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var exercise = textExerciseUtilService.createIndividualTextExercise(course, null, null, null);
        var other = textExerciseUtilService.createIndividualTextExercise(course, null, null, null);
        var participation = participationUtilService.createAndSaveParticipationForExercise(exercise, student.getLogin());
        participationUtilService.createSubmissionAndResult(participation, 80, false);
        var first = competencyUtilService.createCompetency(course);
        var second = competencyUtilService.createCompetency(course);
        var empty = competencyUtilService.createCompetency(course);
        competencyExerciseLinkRepository.saveAll(
                List.of(new CompetencyExerciseLink(first, exercise, 1), new CompetencyExerciseLink(second, exercise, 0.5), new CompetencyExerciseLink(second, other, 0.5)));

        queryInterceptor.startQueryCount();
        var results = competencyProgressService.updateProgressForLearningPath(Set.of(first, second, empty), student);
        // Snapshots, exercise links, results, submission counts, lecture units and a single link check for all inserts.
        var reads = queryInterceptor.getStatements().stream().filter(sql -> sql.startsWith("select ")).toList();
        assertThat(reads).hasSize(6);
        assertThat(reads).filteredOn(sql -> sql.contains("join result ")).hasSize(1);
        assertThat(results.get(first.getId()).getProgress()).isEqualTo(80);
        assertThat(results.get(second.getId()).getProgress()).isEqualTo(40);
        assertThat(results.get(empty.getId()).getProgress()).isEqualTo(100);
        assertThat(competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(second.getId(), student.getId()).getProgress()).isEqualTo(40);
    }

    @ParameterizedTest
    @EnumSource(value = AssessmentType.class, names = { "MANUAL", "SEMI_AUTOMATIC" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void refreshesStoredMasteryOnPublicationWithoutAnotherSubmission(AssessmentType type) {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var exercise = textExerciseUtilService.createIndividualTextExercise(course, null, null, ZonedDateTime.now().plusDays(1));
        var participation = participationUtilService.createAndSaveParticipationForExercise(exercise, student.getLogin());
        var suggestion = participationUtilService.createSubmissionAndResult(participation, 30, true);
        suggestion.setAssessmentType(AssessmentType.AUTOMATIC_ATHENA);
        suggestion.setSuccessful(true);
        var assessment = participationUtilService.createSubmissionAndResult(participation, 80, true);
        assessment.setAssessmentType(type);
        resultRepository.saveAllAndFlush(List.of(suggestion, assessment));
        var competency = competencyUtilService.createCompetencyWithExercise(course, exercise);

        competencyProgressService.updateProgressByLearningObjectSync(exercise, Set.of(student));
        assertThat(competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(competency.getId(), student.getId()).getProgress()).isEqualTo(30);

        exercise.setAssessmentDueDate(ZonedDateTime.now().minusMinutes(1));
        exerciseRepository.saveAndFlush(exercise);
        singleUserNotificationService.notifyUsersAboutAssessedExerciseSubmission(exercise);
        await().untilAsserted(() -> {
            assertThat(competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(competency.getId(), student.getId()).getProgress()).isEqualTo(80);
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void failedRefreshRollsBackWritesMadeAfterLoadingTheSnapshot() {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        competencyProgressUtilService.createCompetencyProgress(courseCompetency, student, 80, 1);
        var competencyId = courseCompetency.getId();
        var userId = student.getId();
        var failure = new IllegalStateException("Refresh failed after saving progress");
        assertThatThrownBy(() -> competencyProgressRepository.withProgressSnapshot(Set.of(competencyId), Set.of(userId), rows -> {
            var previous = rows.getFirst();
            var calculated = new CompetencyProgress();
            calculated.setProgress(20.0);
            calculated.setConfidence(previous.confidence());
            calculated.setConfidenceReason(previous.confidenceReason());
            assertThat(competencyProgressRepository.saveProgressBatch(competencyId, Map.of(userId, previous), Map.of(userId, calculated))).isEmpty();
            assertThat(competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(competencyId, userId).getProgress()).isEqualTo(20);
            throw failure;
        })).isInstanceOf(RuntimeException.class).hasMessageContaining(failure.getMessage());
        assertThat(competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(competencyId, userId).getProgress()).isEqualTo(80);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void findUserIdsWithProgress_readsOnlyTheSelectedCompetencyInOneQuery() {
        var student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        competencyProgressUtilService.createCompetencyProgress(courseCompetency, student1, 0, 1);
        competencyProgressUtilService.createCompetencyProgress(courseCompetency, student2, 80, 1);
        var otherCompetency = competencyUtilService.createCompetency(course, "other");
        competencyProgressUtilService.createCompetencyProgress(otherCompetency, student1, 50, 1);

        var userIds = assertThatDb(() -> competencyProgressRepository.findUserIdsWithProgressByCompetencyId(courseCompetency.getId())).hasBeenCalledTimes(1);

        assertThat(userIds).containsExactlyInAnyOrder(student1.getId(), student2.getId());
        assertThat(competencyProgressRepository.findUserIdsWithProgressByCompetencyId(otherCompetency.getId())).containsExactly(student1.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void lectureCompletionAndUndoRefreshOnlyTheCurrentStudent() throws Exception {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var competency = competencyUtilService.createCompetency(course);
        competencyLectureUnitLinkRepository.save(new CompetencyLectureUnitLink(competency, textUnitOfLectureOne, 1));
        var url = "/api/lecture/lectures/" + textUnitOfLectureOne.getLecture().getId() + "/lecture-units/" + textUnitOfLectureOne.getId() + "/completion?completed=";

        var other = competencyUtilService.createCompetency(course);
        competencyLectureUnitLinkRepository.save(new CompetencyLectureUnitLink(other, textUnitOfLectureOne, 1));
        var refreshed = request.postWithResponseBody(url + "true&competencyId=" + competency.getId(), null, CompetencyProgressDTO.class, HttpStatus.OK, null);
        assertThat(refreshed.progress()).isEqualTo(100);
        await().untilAsserted(() -> assertThat(competencyProgressRepository.findByCompetencyIdAndUserId(other.getId(), student.getId()))
                .hasValueSatisfying(progress -> assertThat(progress.getProgress()).isEqualTo(100)));
        await().untilAsserted(() -> assertThat(competencyProgressRepository.findByCompetencyIdAndUserId(competency.getId(), student.getId()))
                .hasValueSatisfying(progress -> assertThat(progress.getProgress()).isEqualTo(100)));

        request.postWithoutLocation(url + "false", null, HttpStatus.OK, null);
        await().untilAsserted(() -> assertThat(competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(competency.getId(), student.getId()).getProgress()).isZero());
        assertThat(competencyProgressRepository.findUserIdsWithProgressByCompetencyId(competency.getId())).containsExactly(student.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void completedLectureUnitCountsOnceWhenOtherStudentsAlsoCompletedIt() {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var other = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        var competency = competencyUtilService.createCompetency(course);
        competencyLectureUnitLinkRepository.save(new CompetencyLectureUnitLink(competency, textUnitOfLectureOne, 1));
        var unit = textUnitRepository.findById(textUnitOfLectureOne.getId()).orElseThrow();
        lectureUnitService.setLectureUnitCompletion(unit.getId(), student.getId(), true);
        lectureUnitService.setLectureUnitCompletion(unit.getId(), other.getId(), true);

        competencyProgressService.updateProgressByLearningObjectSync(unit, Set.of(student, other));

        for (var learner : Set.of(student, other)) {
            assertThat(competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(competency.getId(), learner.getId()).getProgress()).isEqualTo(100);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void ignoresIncompleteAssessmentsAndFailedSuggestionsForNewLearners() {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var exercise = textExerciseUtilService.createIndividualTextExercise(course, null, null, null);
        var competency = competencyUtilService.createCompetencyWithExercise(course, exercise);
        var participation = participationUtilService.createAndSaveParticipationForExercise(exercise, student.getLogin());
        var incomplete = participationUtilService.createSubmissionAndResult(participation, 30, true);
        incomplete.setCompletionDate(null);
        var suggestion = participationUtilService.createSubmissionAndResult(participation, 80, false);
        suggestion.setAssessmentType(AssessmentType.AUTOMATIC_ATHENA);
        suggestion.setSuccessful(false);
        resultDates.saveAllAndFlush(List.of(incomplete, suggestion));
        var ids = List.of(incomplete.getId(), suggestion.getId());

        assertThat(cursors.findTargets(ids)).isEmpty();

        competencyProgressUtilService.createCompetencyProgress(competency, student, 80, 1);
        assertThat(cursors.findTargets(ids)).containsExactly(new CompetencyRefreshCursorRepository.Target(competency.getId(), student.getId()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void ranksOnlyReleasedAssessmentsForMastery() {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var exercise = textExerciseUtilService.createIndividualTextExercise(course, null, null, ZonedDateTime.now().plusDays(1));
        var participation = participationUtilService.createAndSaveParticipationForExercise(exercise, student.getLogin());
        resultRepository.save(participationUtilService.createSubmissionAndResult(participation, 30, true).assessmentType(AssessmentType.AUTOMATIC));
        resultRepository.save(participationUtilService.createSubmissionAndResult(participation, 80, true).assessmentType(AssessmentType.MANUAL));

        var exercises = Set.of(exercise.getId());
        var learners = Set.of(student.getId());
        assertThat(courseCompetencyRepository.findMasteryResults(exercises, learners)).extracting(MasteryResultDTO::score).containsExactly(30.0);

        exercise.setAssessmentDueDate(ZonedDateTime.now().minusDays(1));
        exerciseRepository.save(exercise);
        assertThat(courseCompetencyRepository.findMasteryResults(exercises, learners)).extracting(MasteryResultDTO::score).containsExactly(80.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void refreshesChangedResultsOnlyAfterTheTickAndResumesFromTheCheckpoint() {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var exercise = textExerciseUtilService.createIndividualTextExercise(course, null, null, null);
        var competency = competencyUtilService.createCompetency(course);
        competencyExerciseLinkRepository.save(new CompetencyExerciseLink(competency, exercise, 1));
        var participation = participationUtilService.createAndSaveParticipationForExercise(exercise, student.getLogin());
        var first = participationUtilService.createSubmissionAndResult(participation, 30, true);
        var latest = participationUtilService.createSubmissionAndResult(participation, 80, false);
        var start = cursors.findByIdElseThrow(1L).getModifiedAt();
        resultDates.setModificationTime(List.of(first.getId(), latest.getId()), start.plusSeconds(10));

        assertThat(competencyProgressRepository.findUserIdsWithProgressByCompetencyId(competency.getId())).isEmpty();
        new CompetencyProgressScheduler(cursors, competencyProgressRepository, competencyProgressService, Optional.of(Clock.fixed(start.plusSeconds(60), ZoneOffset.UTC)))
                .refresh();
        assertThat(competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(competency.getId(), student.getId()).getProgress()).isEqualTo(80);
        assertThat(cursors.findByIdElseThrow(1L).getModifiedAt()).isAfter(start.plusSeconds(10));

        latest.setCompletionDate(null);
        resultDates.saveAndFlush(latest);
        resultDates.setModificationTime(List.of(latest.getId()), start.plusSeconds(70));
        new CompetencyProgressScheduler(cursors, competencyProgressRepository, competencyProgressService, Optional.of(Clock.fixed(start.plusSeconds(120), ZoneOffset.UTC)))
                .refresh();
        assertThat(competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(competency.getId(), student.getId()).getProgress()).isEqualTo(30);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletedResultFallsBackToThePreviousAttemptOnTheNextTick() {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var exercise = textExerciseUtilService.createIndividualTextExercise(course, null, null, null);
        var participation = participationUtilService.createAndSaveParticipationForExercise(exercise, student.getLogin());
        participationUtilService.createSubmissionAndResult(participation, 30, true);
        var latest = participationUtilService.createSubmissionAndResult(participation, 80, false);
        var competency = competencyUtilService.createCompetency(course);
        competencyExerciseLinkRepository.save(new CompetencyExerciseLink(competency, exercise, 1));

        competencyProgressService.updateProgressByLearningObjectSync(exercise, Set.of(student));
        assertThat(competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(competency.getId(), student.getId()).getProgress()).isEqualTo(80);

        resultService.deleteResult(latest);
        progressScheduler.refresh();
        assertThat(competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(competency.getId(), student.getId()).getProgress()).isEqualTo(30);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void concurrentProgressChangeInvalidatesBothUnchangedAndModifiedCalculations() {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var competency = competencyUtilService.createCompetency(course);
        competencyProgressUtilService.createCompetencyProgress(competency, student, 100, 1);
        var userId = student.getId();
        var current = competencyProgressRepository.findProgressForRefresh(Set.of(competency.getId()), Set.of(userId)).getFirst();
        // Changes within the timestamp precision of the database can share a modification date.
        var previous = new MasteryProgressDTO(competency.getId(), userId, 0.0, current.confidence(), current.confidenceReason(), current.modified());
        var calculated = new CompetencyProgress();
        calculated.setConfidence(previous.confidence());
        calculated.setConfidenceReason(previous.confidenceReason());
        for (double progress : List.of(0.0, 50.0)) {
            calculated.setProgress(progress);
            assertThat(competencyProgressRepository.saveProgressBatch(competency.getId(), Map.of(userId, previous), Map.of(userId, calculated))).containsExactly(userId);
        }
        assertThat(competencyProgressRepository.findProgressForRefresh(Set.of(competency.getId()), Set.of(userId))).containsExactly(current);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void progressUpdateRejectsAStaleCalculation() {
        var user = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        long competencyId = courseCompetency.getId();
        competencyProgressUtilService.createCompetencyProgress(courseCompetency, user, 20, 1);
        var userId = user.getId();
        var original = competencyProgressRepository.findProgressForRefresh(Set.of(competencyId), Set.of(userId)).getFirst();
        var calculated = new CompetencyProgress();
        calculated.setConfidence(original.confidence());
        calculated.setConfidenceReason(original.confidenceReason());
        calculated.setProgress(80.0);

        assertThat(competencyProgressRepository.saveProgressBatch(competencyId, Map.of(userId, original), Map.of(userId, calculated))).isEmpty();
        calculated.setProgress(30.0);
        assertThat(competencyProgressRepository.saveProgressBatch(competencyId, Map.of(userId, original), Map.of(userId, calculated))).containsExactly(userId);
        assertThat(competencyProgressRepository.findByCompetencyIdAndUserId(competencyId, user.getId()).orElseThrow().getProgress()).isEqualTo(80.0);
    }

    private Result createExerciseParticipationSubmissionAndResult(Exercise exercise, StudentParticipation studentParticipation, double pointsOfExercise,
            double bonusPointsOfExercise, long scoreAwarded, boolean rated, Supplier<Submission> submissionConstructor, int numberOfSubmissions) {
        if (!exercise.getMaxPoints().equals(pointsOfExercise)) {
            exercise.setMaxPoints(pointsOfExercise);
        }
        if (!exercise.getBonusPoints().equals(bonusPointsOfExercise)) {
            exercise.setBonusPoints(bonusPointsOfExercise);
        }
        exerciseRepository.save(exercise);

        Submission submission = null;

        for (int i = 0; i < numberOfSubmissions; i++) {
            submission = submissionConstructor.get();
            submission.setType(SubmissionType.MANUAL);
            submission.setParticipation(studentParticipation);
            submission = submissionRepository.save(submission);
        }

        // result
        Result result = ParticipationFactory.generateResult(rated, scoreAwarded);
        result.setCompletionDate(ZonedDateTime.now());
        result.setSubmission(submission);
        result.setExerciseId(exercise.getId());
        result = resultRepository.save(result);

        submission.addResult(result);
        submissionRepository.save(submission);

        return result;
    }

    private Result createTextExerciseParticipationSubmissionAndResult(TextExercise exercise, Participant participant, double pointsOfExercise, double bonusPointsOfExercise,
            long scoreAwarded, boolean rated) {
        StudentParticipation studentParticipation = participationService.startExercise(exercise, participant, false);
        return createExerciseParticipationSubmissionAndResult(exercise, studentParticipation, pointsOfExercise, bonusPointsOfExercise, scoreAwarded, rated, TextSubmission::new, 1);
    }

    private ProgrammingExercise createProgrammingExercise(int i, CourseCompetency competency) {
        ProgrammingExercise programmingExercise = ProgrammingExerciseFactory.generateProgrammingExercise(null, null, course);

        programmingExercise.setMaxPoints(i * 10.0);
        programmingExercise.setDifficulty(i == 1 ? DifficultyLevel.EASY : i == 2 ? DifficultyLevel.MEDIUM : DifficultyLevel.HARD);
        programmingExercise = programmingExerciseRepository.save(programmingExercise);

        CompetencyExerciseLink link = new CompetencyExerciseLink(competency, programmingExercise, 1);
        programmingExercise = (ProgrammingExercise) competencyExerciseLinkRepository.save(link).getExercise();
        return programmingExercise;
    }

    private Result createProgrammingExerciseParticipationSubmissionAndResult(ProgrammingExercise exercise, Participant participant, long scoreAwarded, boolean rated,
            int numberOfSubmissions) {
        StudentParticipation studentParticipation = participationUtilService.createAndSaveParticipationForExercise(exercise, participant.getParticipantIdentifier());
        return createExerciseParticipationSubmissionAndResult(exercise, studentParticipation, exercise.getMaxPoints(), 0, scoreAwarded, rated, ProgrammingSubmission::new,
                numberOfSubmissions);
    }

    @Override
    CourseCompetencyResponseDTO getCall(long courseId, long competencyId, HttpStatus expectedStatus) throws Exception {
        return request.get("/api/atlas/courses/" + courseId + "/course-competencies/" + competencyId, expectedStatus, CourseCompetencyResponseDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldReturnCompetencyForStudent() throws Exception {
        queryInterceptor.startQueryCount();
        super.shouldReturnCompetencyForStudent();
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.startsWith("select exists(") && sql.contains(" from user_course_role ")).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testShouldOnlySendUserSpecificData() throws Exception {
        super.testShouldOnlySendUserSpecificData(TEST_PREFIX);
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor42", roles = "USER")
    void shouldReturnForbiddenForUserNotInCourse() throws Exception {
        super.shouldReturnForbiddenForUserNotInCourse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldReturnBadRequestForWrongCourse() throws Exception {
        super.shouldReturnBadRequestForWrongCourse();
    }

    @Override
    List<CourseCompetencyResponseDTO> getAllCall(long courseId, HttpStatus expectedStatus) throws Exception {
        return request.getList("/api/atlas/courses/" + courseId + "/course-competencies", expectedStatus, CourseCompetencyResponseDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldReturnCompetenciesForStudentOfCourse() throws Exception {
        super.shouldReturnCompetenciesForCourse(new Competency());
    }

    @Override
    List<CourseCompetencyResponseDTO> getAllFilteredCall(long courseId, HttpStatus expectedStatus) throws Exception {
        return request.getList("/api/atlas/courses/" + courseId + "/course-competencies?filter=true", expectedStatus, CourseCompetencyResponseDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldReturnCompetenciesForStudentOfCourseFiltered() throws Exception {
        super.shouldReturnCompetenciesForCourseFiltered(new Competency());
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "student42", roles = "USER")
    void testShouldReturnForbiddenForStudentNotInCourse() throws Exception {
        super.testShouldReturnForbiddenForStudentNotInCourse();
    }

    @Override
    void deleteCall(long courseId, long competencyId, HttpStatus expectedStatus) {
        throw new UnsupportedOperationException("Not provided");
    }

    @Override
    CourseCompetencyResponseDTO updateCall(long courseId, CourseCompetency competency, HttpStatus expectedStatus) {
        throw new UnsupportedOperationException("Not provided");
    }

    @Override
    CourseCompetencyResponseDTO createCall(long courseId, CourseCompetency competency, HttpStatus expectedStatus) {
        throw new UnsupportedOperationException("Not provided");
    }

    @Override
    CourseCompetencyResponseDTO importCall(long courseId, CompetencyImportOptionsDTO importOptions, HttpStatus expectedStatus) {
        throw new UnsupportedOperationException("Not provided");
    }

    @Override
    List<CourseCompetencyResponseDTO> createBulkCall(long courseId, List<? extends CourseCompetency> competencies, HttpStatus expectedStatus) {
        throw new UnsupportedOperationException("Not provided");
    }

    @Override
    List<CompetencyWithTailRelationDTO> importAllCall(long courseId, CompetencyImportOptionsDTO importOptions, HttpStatus expectedStatus) throws Exception {
        return request.postListWithResponseBody("/api/atlas/courses/" + courseId + "/course-competencies/import-all", importOptions, CompetencyWithTailRelationDTO.class,
                expectedStatus);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldImportAllCompetencies() throws Exception {
        super.shouldImportAllCompetencies(competencyUtilService::createCompetency);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldImportAllCompetenciesWithSomeExisting() throws Exception {
        shouldImportAllCompetenciesWithSomeExisting(Competency::new, 5);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldImportAllExerciseAndLectureWithCompetency() throws Exception {
        super.shouldImportAllExerciseAndLectureWithCompetency();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldImportAllExerciseAndLectureWithCompetencyAndChangeDates() throws Exception {
        super.shouldImportAllExerciseAndLectureWithCompetencyAndChangeDates();
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor42", roles = "USER")
    void shouldReturnForbiddenForInstructorNotInCourse() throws Exception {
        super.shouldReturnForbiddenForInstructorNotInCourse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldReturnBadRequestForImportFromSameCourse() throws Exception {
        super.shouldReturnBadRequestForImportFromSameCourse();
    }

    @Override
    List<CompetencyImportResponseDTO> importStandardizedCall(long courseId, List<Long> idList, HttpStatus expectedStatus) {
        throw new UnsupportedOperationException("Not provided");
    }

    @Override
    List<CompetencyWithTailRelationDTO> importBulkCall(long courseId, CompetencyImportOptionsDTO importOptions, HttpStatus expectedStatus) {
        throw new UnsupportedOperationException("Not provided");
    }

    @Nested
    class GetCompetencyCourseProgress {

        @BeforeEach
        void cleanupCompetencyExerciseLinks() {
            // Remove any exercise links that might have been added by other nested classes running in parallel.
            // This ensures test isolation by keeping only textExercise and teamTextExercise linked to the competency.
            var allLinks = competencyExerciseLinkRepository.findAllByCompetencyId(courseCompetency.getId());
            var linksToDelete = allLinks.stream()
                    .filter(link -> !link.getExercise().getId().equals(textExercise.getId()) && !link.getExercise().getId().equals(teamTextExercise.getId())).toList();
            competencyExerciseLinkRepository.deleteAll(linksToDelete);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldGetCompetencyCourseProgressWhenTeamExercise() throws Exception {
            User tutor = userTestRepository.findOneByLogin(TEST_PREFIX + "tutor1").orElseThrow();
            var teams = teamUtilService.addTeamsForExerciseFixedTeamSize(TEST_PREFIX, "lgi", teamTextExercise, 2, tutor, 1);

            createTextExerciseParticipationSubmissionAndResult(teamTextExercise, teams.getFirst(), 10.0, 0.0, 100, true);  // will be ignored in favor of last submission from team
            createTextExerciseParticipationSubmissionAndResult(teamTextExercise, teams.getFirst(), 10.0, 0.0, 50, false);

            createTextExerciseParticipationSubmissionAndResult(teamTextExercise, teams.get(1), 10.0, 0.0, 10, false);
            createTextExerciseParticipationSubmissionAndResult(textExercise, userUtilService.getUserByLogin(TEST_PREFIX + "student1"), 10.0, 0.0, 100, true);

            CourseCompetencyProgressDTO courseCompetencyProgress = request.get(
                    "/api/atlas/courses/" + course.getId() + "/course-competencies/" + courseCompetency.getId() + "/course-progress", HttpStatus.OK,
                    CourseCompetencyProgressDTO.class);

            // Each exercise has equal weight, even though the team exercise has two scores and the individual one only one.
            assertThat(courseCompetencyProgress.averageStudentScore()).isEqualTo(65);
            assertCourseAverageMatchesOverview(courseCompetencyProgress);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldRejectCompetencyOfAnotherCourse() throws Exception {
            var otherCourse = courseUtilService.createEnrolledCourse(TEST_PREFIX);
            var otherCompetency = competencyUtilService.createCompetency(otherCourse);

            request.get("/api/atlas/courses/" + course.getId() + "/course-competencies/" + otherCompetency.getId() + "/course-progress", HttpStatus.BAD_REQUEST,
                    CourseCompetencyProgressDTO.class);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldGetCompetencyCourseProgress() throws Exception {
            User student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
            User student2 = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
            User instructor1 = userTestRepository.findOneByLogin(TEST_PREFIX + "instructor1").orElseThrow();

            createTextExerciseParticipationSubmissionAndResult(textExercise, student1, 10.0, 0.0, 100, true);  // will be ignored in favor of last submission from team
            createTextExerciseParticipationSubmissionAndResult(textExercise, student1, 10.0, 0.0, 50, false);
            createTextExerciseParticipationSubmissionAndResult(textExercise, student2, 10.0, 0.0, 10, false);

            createTextExerciseParticipationSubmissionAndResult(textExercise, instructor1, 10.0, 0.0, 100, true); // will be ignored as not a student

            CourseCompetencyProgressDTO courseCompetencyProgress = request.get(
                    "/api/atlas/courses/" + course.getId() + "/course-competencies/" + courseCompetency.getId() + "/course-progress", HttpStatus.OK,
                    CourseCompetencyProgressDTO.class);

            assertThat(courseCompetencyProgress.averageStudentScore()).isEqualTo(53.3);
            assertCourseAverageMatchesOverview(courseCompetencyProgress);
        }

        private void assertCourseAverageMatchesOverview(CourseCompetencyProgressDTO progress) throws Exception {
            var overview = request.getList("/api/atlas/courses/" + course.getId() + "/course-competencies/course-progress", HttpStatus.OK, CourseCompetencyProgressDTO.class);
            assertThat(overview).filteredOn(row -> row.competencyId() == progress.competencyId()).singleElement()
                    .satisfies(row -> assertThat(row.averageStudentScore()).isEqualTo(progress.averageStudentScore()));
        }
    }

    @Nested
    class GetCompetencyStudentProgress {

        private ProgrammingExercise[] programmingExercises;

        @BeforeEach
        void setupTestScenario() {
            programmingExercises = IntStream.range(1, 4).mapToObj(i -> createProgrammingExercise(i, courseCompetency)).toArray(ProgrammingExercise[]::new);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void getCompetencyStudentProgressShouldReturnProgress() throws Exception {
            User student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
            lectureUnitService.setLectureUnitCompletion(textUnitOfLectureOne.getId(), student1.getId(), true);

            createTextExerciseParticipationSubmissionAndResult(textExercise, student1, 10.0, 0.0, 90, true);
            createTextExerciseParticipationSubmissionAndResult(textExercise, student1, 10.0, 0.0, 85, false);

            CompetencyProgressDTO studentCompetencyProgress1 = request.putWithResponseBody(
                    "/api/atlas/courses/" + course.getId() + "/course-competencies/" + courseCompetency.getId() + "/student-progress", null, CompetencyProgressDTO.class,
                    HttpStatus.OK);

            assertThat(studentCompetencyProgress1.progress()).isEqualTo(22);
            assertThat(studentCompetencyProgress1.confidence()).isEqualTo(0.75);

            lectureUnitService.setLectureUnitCompletion(attachmentVideoUnitOfLectureOne.getId(), student1.getId(), true);

            queryInterceptor.startQueryCount();
            CompetencyProgressDTO studentCompetencyProgress2 = request.get(
                    "/api/atlas/courses/" + course.getId() + "/course-competencies/" + courseCompetency.getId() + "/student-progress", HttpStatus.OK, CompetencyProgressDTO.class);

            assertThat(studentCompetencyProgress2.progress()).isEqualTo(22);
            assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from competency_user ")).singleElement().asString().doesNotContain(" join ");
            assertThat(studentCompetencyProgress2.confidence()).isEqualTo(0.75);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void getCompetencyStudentProgressMultipleExercises() throws Exception {

            User student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
            Result textResult = createTextExerciseParticipationSubmissionAndResult(textExercise, student1, textExercise.getMaxPoints(), 0.0, 90, true);
            Result programming1Result = createProgrammingExerciseParticipationSubmissionAndResult(programmingExercises[0], student1, 85, true, 10);
            Result programming2Result = createProgrammingExerciseParticipationSubmissionAndResult(programmingExercises[1], student1, 75, false, 1);
            Result programming3Result = createProgrammingExerciseParticipationSubmissionAndResult(programmingExercises[2], student1, 95, false, 1);

            // This case tests difficulty/quick-solving confidence, not the second in which each score happened to be saved.
            assertThat(resultDates.setModificationTime(List.of(textResult.getId(), programming1Result.getId(), programming2Result.getId(), programming3Result.getId()),
                    java.time.Instant.parse("2026-01-01T00:00:00Z"))).isEqualTo(4);

            CompetencyProgressDTO studentCompetencyProgress = request.putWithResponseBody(
                    "/api/atlas/courses/" + course.getId() + "/course-competencies/" + courseCompetency.getId() + "/student-progress", null, CompetencyProgressDTO.class,
                    HttpStatus.OK);

            // No lecture units are completed and no participation in team exercise
            assertThat(studentCompetencyProgress.progress()).isEqualTo(54);
            // Slightly more points in an easy exercise but solved one programming exercise quickly
            assertThat(studentCompetencyProgress.confidence()).isCloseTo(1.327, within(0.001));
        }
    }

    @Nested
    class GetCompetenciesForImport {

        @Test
        @WithMockUser(username = OTHER_PREFIX + "instructor42", roles = "USER")
        void shouldNotGetCompetenciesForInstructorOfOtherCourse() throws Exception {
            // configure search so all competencies would get returned
            final var search = pageableSearchUtilService.configureCompetencySearch("", "", "", "");
            var result = request.getSearchResult("/api/atlas/course-competencies/for-import", HttpStatus.OK, CourseCompetencyResponseDTO.class,
                    pageableSearchUtilService.searchMapping(search));
            assertThat(result.getResultsOnPage()).isEmpty();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldGetCompetenciesFromOwnCourses() throws Exception {
            final var search = pageableSearchUtilService.configureCompetencySearch(courseCompetency.getTitle(), "", course.getTitle(), "");
            var result = request.getSearchResult("/api/atlas/course-competencies/for-import", HttpStatus.OK, CourseCompetencyResponseDTO.class,
                    pageableSearchUtilService.searchMapping(search));
            assertThat(result.getResultsOnPage()).hasSize(1);
        }

        @Test
        @WithMockUser(username = "admin", roles = "ADMIN")
        void shouldGetCompetenciesAsAdmin() throws Exception {
            final var search = pageableSearchUtilService.configureCompetencySearch(courseCompetency.getTitle(), "", course.getTitle(), "");
            final var result = request.getSearchResult("/api/atlas/course-competencies/for-import", HttpStatus.OK, CourseCompetencyResponseDTO.class,
                    pageableSearchUtilService.searchMapping(search));
            assertThat(result.getResultsOnPage()).hasSize(1);
        }
    }

    @Nested
    class GetTitle {

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void shouldReturnCompetencyTitleWhenCompetencyExists() throws Exception {
            String title = request.get("/api/atlas/course-competencies/" + courseCompetency.getId() + "/title", HttpStatus.OK, String.class);
            assertThat(title).isEqualTo(courseCompetency.getTitle());
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "outsider", roles = "USER")
        void shouldRefuseUserOutsideTheCourse() throws Exception {
            userUtilService.createAndSaveUser(TEST_PREFIX + "outsider");
            request.get("/api/atlas/course-competencies/" + courseCompetency.getId() + "/title", HttpStatus.FORBIDDEN, String.class);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void shouldReturnNotFoundWhenCompetencyNotExists() throws Exception {
            request.get("/api/atlas/course-competencies/12312321321/title", HttpStatus.NOT_FOUND, String.class);
        }
    }

    @Nested
    class GetCourseCompetencyTitles {

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldGetCourseCompetencyTitles() throws Exception {
            competencyUtilService.createCompetencies(course, 5);
            var competencyTitles = courseCompetencyRepository.findAllForCourse(course.getId()).stream().map(CourseCompetency::getTitle).toList();
            prerequisiteUtilService.createPrerequisites(course, 5);
            var prerequisiteTitles = prerequisiteRepository.findAllByCourseIdOrderById(course.getId()).stream().map(CourseCompetency::getTitle).toList();
            var expectedTitles = Stream.concat(competencyTitles.stream(), prerequisiteTitles.stream()).toList();

            final var actualTitles = request.getList("/api/atlas/courses/" + course.getId() + "/course-competencies/titles", HttpStatus.OK, String.class);

            assertThat(actualTitles).containsAll(expectedTitles);
        }
    }

    @Nested
    class CreateCompetencyRelation {

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldCreateForEditor() throws Exception {
            var headCompetency = competencyUtilService.createCompetency(course);
            var relationToCreate = new CompetencyRelation();
            relationToCreate.setTailCompetency(courseCompetency);
            relationToCreate.setHeadCompetency(headCompetency);
            relationToCreate.setType(RelationType.EXTENDS);

            request.postWithResponseBody("/api/atlas/courses/" + course.getId() + "/course-competencies/relations", CompetencyRelationDTO.of(relationToCreate),
                    CompetencyRelationDTO.class, HttpStatus.OK);

            var relations = competencyRelationRepository.findAllWithHeadAndTailByCourseId(course.getId());
            assertThat(relations).hasSize(1);
            assertThat(relations.stream().findFirst().get().getType()).isEqualTo(RelationType.EXTENDS);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void shouldReturnBadRequestWhenCompetencyNotExists() throws Exception {
            var persistedCompetency = competencyUtilService.createCompetency(course);
            var relationHeadNotPers = new CompetencyRelationDTO(null, persistedCompetency.getId(), Long.MAX_VALUE, RelationType.EXTENDS);

            request.post("/api/atlas/courses/" + course.getId() + "/course-competencies/relations", relationHeadNotPers, HttpStatus.NOT_FOUND);

            var relationTailNotPers = new CompetencyRelationDTO(null, Long.MAX_VALUE, persistedCompetency.getId(), RelationType.EXTENDS);

            request.post("/api/atlas/courses/" + course.getId() + "/course-competencies/relations", relationTailNotPers, HttpStatus.NOT_FOUND);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void shouldReturnBadRequestWhenTypeNotPresent() throws Exception {
            var headCompetency = competencyUtilService.createCompetency(course);
            var relationToCreate = new CompetencyRelation();
            relationToCreate.setTailCompetency(courseCompetency);
            relationToCreate.setHeadCompetency(headCompetency);
            // relation type must be set
            relationToCreate.setType(null);

            request.post("/api/atlas/courses/" + course.getId() + "/course-competencies/relations", CompetencyRelationDTO.of(relationToCreate), HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void shouldReturnBadRequestForCircularRelations() throws Exception {
            Competency competency2 = competencyUtilService.createCompetency(course);
            Competency competency3 = competencyUtilService.createCompetency(course);

            createRelation(courseCompetency, competency2, RelationType.EXTENDS);
            createRelation(competency2, competency3, RelationType.MATCHES);

            var relation = new CompetencyRelation();
            relation.setTailCompetency(competency3);
            relation.setHeadCompetency(courseCompetency);
            relation.setType(RelationType.ASSUMES);

            var response = request.postWithoutResponseBody("/api/atlas/courses/" + course.getId() + "/course-competencies/relations", CompetencyRelationDTO.of(relation),
                    HttpStatus.BAD_REQUEST, null);

            assertThat(response.getContentAsString()).contains("error.competencyRelationCircular");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldUpdateForEditor() throws Exception {
            var headCompetency = competencyUtilService.createCompetency(course);
            var relationToCreate = new CompetencyRelation();
            relationToCreate.setTailCompetency(courseCompetency);
            relationToCreate.setHeadCompetency(headCompetency);
            relationToCreate.setType(RelationType.EXTENDS);

            request.postWithResponseBody("/api/atlas/courses/" + course.getId() + "/course-competencies/relations", CompetencyRelationDTO.of(relationToCreate),
                    CompetencyRelationDTO.class, HttpStatus.OK);

            var relations = competencyRelationRepository.findAllWithHeadAndTailByCourseId(course.getId());
            assertThat(relations).hasSize(1);
            var relation = relations.stream().findFirst().get();
            assertThat(relation.getType()).isEqualTo(RelationType.EXTENDS);

            request.patch("/api/atlas/courses/" + course.getId() + "/course-competencies/relations/" + relation.getId(),
                    new UpdateCourseCompetencyRelationDTO(RelationType.MATCHES), HttpStatus.NO_CONTENT);

            relations = competencyRelationRepository.findAllWithHeadAndTailByCourseId(course.getId());
            assertThat(relations).hasSize(1);
            assertThat(relations.stream().findFirst().get().getType()).isEqualTo(RelationType.MATCHES);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void getCompetencyRelationsShouldGetRelations() throws Exception {
        Competency competency2 = competencyUtilService.createCompetency(course);
        Competency competency3 = competencyUtilService.createCompetency(course);

        var relation = createRelation(courseCompetency, competency2, RelationType.EXTENDS);
        var relation2 = createRelation(competency2, competency3, RelationType.EXTENDS);
        var expectedRelations = Set.of(new CompetencyRelationDTO(relation.getId(), relation.getTailCompetency().getId(), relation.getHeadCompetency().getId(), relation.getType()),
                new CompetencyRelationDTO(relation2.getId(), relation2.getTailCompetency().getId(), relation2.getHeadCompetency().getId(), relation2.getType()));

        var otherCourseCompetency = competencyUtilService.createCompetency(course2);
        createRelation(competency2, otherCourseCompetency, RelationType.ASSUMES);
        createRelation(otherCourseCompetency, competency3, RelationType.MATCHES);
        var projected = assertThatDb(() -> competencyRelationRepository.findRelationDTOsByCourseId(course.getId())).hasBeenCalledTimes(1);
        assertThat(projected).isEqualTo(expectedRelations);

        var actualRelations = request.getSet("/api/atlas/courses/" + course.getId() + "/course-competencies/relations", HttpStatus.OK, CompetencyRelationDTO.class);

        assertThat(actualRelations).hasSize(2);
        assertThat(actualRelations).isEqualTo(expectedRelations);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteCompetencyRelationShouldDeleteRelation() throws Exception {
        Competency competency2 = competencyUtilService.createCompetency(course);

        var relation = createRelation(courseCompetency, competency2, RelationType.EXTENDS);

        request.delete("/api/atlas/courses/" + course.getId() + "/course-competencies/relations/" + relation.getId(), HttpStatus.OK);

        var relations = competencyRelationRepository.findAllWithHeadAndTailByCourseId(course.getId());
        assertThat(relations).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteCompetencyRelationShouldKeepARelationToAnotherCourse() throws Exception {
        var relation = createRelation(courseCompetency, competencyUtilService.createCompetency(course2), RelationType.EXTENDS);

        request.delete("/api/atlas/courses/" + course.getId() + "/course-competencies/relations/" + relation.getId(), HttpStatus.BAD_REQUEST);

        assertThat(competencyRelationRepository.existsById(relation.getId())).isTrue();
    }

    @Test
    void deletingASingleCompetencyLinkShouldKeepTheOtherLinks() {
        Competency second = competencyUtilService.createCompetency(course);
        competencyExerciseLinkRepository.save(new CompetencyExerciseLink(second, textExercise, 1));
        competencyLectureUnitLinkRepository.save(new CompetencyLectureUnitLink(second, textUnitOfLectureOne, 1));

        competencyExerciseLinkRepository.deleteByExerciseIdAndCompetencyIds(textExercise.getId(), Set.of(courseCompetency.getId()));
        competencyLectureUnitLinkRepository.deleteByLectureUnitIdAndCompetencyId(textUnitOfLectureOne.getId(), courseCompetency.getId());

        assertThat(competencyExerciseLinkRepository.findByExerciseIdAndCompetencyId(textExercise.getId(), courseCompetency.getId())).isEmpty();
        assertThat(competencyExerciseLinkRepository.findByExerciseIdAndCompetencyId(textExercise.getId(), second.getId())).isPresent();
        assertThat(competencyExerciseLinkRepository.findByExerciseIdAndCompetencyId(teamTextExercise.getId(), courseCompetency.getId())).isPresent();
        assertThat(competencyLectureUnitLinkRepository.findByLectureUnitIdAndCompetencyId(textUnitOfLectureOne.getId(), courseCompetency.getId())).isEmpty();
        assertThat(competencyLectureUnitLinkRepository.findByLectureUnitIdAndCompetencyId(textUnitOfLectureOne.getId(), second.getId())).isPresent();
        assertThat(competencyLectureUnitLinkRepository.findByLectureUnitIdAndCompetencyId(attachmentVideoUnitOfLectureOne.getId(), courseCompetency.getId())).isPresent();
    }

    @Nested
    class GetCompetencyContribution {

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void contributionsReadOnlyTheSelectedLinkAndUserInOneStatement() {
            var student = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
            var other = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
            var second = competencyUtilService.createCompetency(course);
            competencyExerciseLinkRepository.save(new CompetencyExerciseLink(second, textExercise, 0.25));
            competencyLectureUnitLinkRepository.save(new CompetencyLectureUnitLink(second, textUnitOfLectureOne, 0.75));
            competencyProgressUtilService.createCompetencyProgress(second, student, 80, 0.5);
            competencyProgressUtilService.createCompetencyProgress(second, other, 100, 1);
            competencyProgressUtilService.createCompetencyProgress(courseCompetency, other, 60, 1);

            var missing = new CompetencyContributionDTO(courseCompetency.getId(), courseCompetency.getTitle(), 1, 0);
            var exercise = assertThatDb(() -> courseCompetencyRepository.findExerciseContributions(textExercise.getId(), student.getLogin())).hasBeenCalledTimes(1);
            assertThat(exercise).containsExactlyInAnyOrder(missing, new CompetencyContributionDTO(second.getId(), second.getTitle(), 0.25, 40));
            var unit = assertThatDb(() -> courseCompetencyRepository.findLectureUnitContributions(textUnitOfLectureOne.getId(), student.getLogin())).hasBeenCalledTimes(1);
            assertThat(unit).containsExactlyInAnyOrder(missing, new CompetencyContributionDTO(second.getId(), second.getTitle(), 0.75, 40));
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void shouldGetCompetencyContributionsForExercise() throws Exception {
            User student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
            Result textResult = createTextExerciseParticipationSubmissionAndResult(textExercise, student1, textExercise.getMaxPoints(), 0.0, 90, true);

            var contributions = assertThatDb(
                    () -> request.getList("/api/atlas/exercises/" + textExercise.getId() + "/contributions", HttpStatus.OK, CompetencyContributionDTO.class))
                    .hasBeenCalledAtMostTimes(2);

            assertThat(contributions).hasSize(1);
            assertThat(contributions.getFirst().competencyId()).isEqualTo(courseCompetency.getId());
            assertThat(contributions.getFirst().title()).isEqualTo(courseCompetency.getTitle());
            assertThat(contributions.getFirst().weight()).isEqualTo(1);
            assertThat(contributions.getFirst().mastery()).isEqualTo(0);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void shouldGetCompetencyContributionsForLectureUnit() throws Exception {
            User student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
            final var lecture = lectureUtilService.createLecture(course);
            final var lectureUnit = lectureUtilService.createTextUnit(lecture);
            lectureUtilService.addLectureUnitsToLecture(lecture, List.of(lectureUnit));
            lectureUtilService.completeLectureUnitForUser(lectureUnit, student1);
            competencyUtilService.linkLectureUnitToCompetency(courseCompetency, lectureUnit);

            var contributions = assertThatDb(
                    () -> request.getList("/api/atlas/lecture-units/" + lectureUnit.getId() + "/contributions", HttpStatus.OK, CompetencyContributionDTO.class))
                    .hasBeenCalledAtMostTimes(2);

            assertThat(contributions).hasSize(1);
            assertThat(contributions.getFirst().competencyId()).isEqualTo(courseCompetency.getId());
            assertThat(contributions.getFirst().title()).isEqualTo(courseCompetency.getTitle());
            assertThat(contributions.getFirst().weight()).isEqualTo(1);
            assertThat(contributions.getFirst().mastery()).isEqualTo(0);
        }
    }

    @Nested
    class GetAllCompetenciesCourseProgress {

        @BeforeEach
        void cleanupCompetencyExerciseLinks() {
            var allLinks = competencyExerciseLinkRepository.findAllByCompetencyId(courseCompetency.getId());
            var linksToDelete = allLinks.stream()
                    .filter(link -> !link.getExercise().getId().equals(textExercise.getId()) && !link.getExercise().getId().equals(teamTextExercise.getId())).toList();
            competencyExerciseLinkRepository.deleteAll(linksToDelete);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldGetAllCompetenciesCourseProgressAsEditor() throws Exception {
            var result = request.getList("/api/atlas/courses/" + course.getId() + "/course-competencies/course-progress", HttpStatus.OK, CourseCompetencyProgressDTO.class);

            assertThat(result).hasSize(1);
            assertThat(result.getFirst().competencyId()).isEqualTo(courseCompetency.getId());
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void shouldGetAllCompetenciesCourseProgressAsInstructor() throws Exception {
            var result = request.getList("/api/atlas/courses/" + course.getId() + "/course-competencies/course-progress", HttpStatus.OK, CourseCompetencyProgressDTO.class);

            assertThat(result).hasSize(1);
            assertThat(result.getFirst().competencyId()).isEqualTo(courseCompetency.getId());
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldReturnEmptyProgressForCourseWithoutCompetencies() throws Exception {
            var emptyCourse = courseUtilService.createEnrolledCourse(TEST_PREFIX);
            var result = request.getList("/api/atlas/courses/" + emptyCourse.getId() + "/course-competencies/course-progress", HttpStatus.OK, CourseCompetencyProgressDTO.class);
            assertThat(result).isEmpty();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldReturnProgressForAllCompetencies() throws Exception {
            var student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
            var student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
            createTextExerciseParticipationSubmissionAndResult(textExercise, student1, 10.0, 0.0, 80, true);

            var secondCompetency = competencyUtilService.createCompetency(course);
            competencyProgressUtilService.createCompetencyProgress(secondCompetency, student1, 100, 1);
            competencyProgressUtilService.createCompetencyProgress(secondCompetency, student2, 0, 1);
            for (int i = 0; i < 4; i++) {
                competencyUtilService.createCompetency(course);
            }

            var result = assertThatDb(
                    () -> request.getList("/api/atlas/courses/" + course.getId() + "/course-competencies/course-progress", HttpStatus.OK, CourseCompetencyProgressDTO.class))
                    .hasBeenCalledAtMostTimes(5);

            assertThat(result).hasSize(6).contains(new CourseCompetencyProgressDTO(secondCompetency.getId(), 2, 1, 0));
            assertThat(result).filteredOn(dto -> dto.competencyId() == courseCompetency.getId()).singleElement()
                    .satisfies(dto -> assertThat(dto.averageStudentScore()).isEqualTo(80));
            assertThat(result).filteredOn(dto -> dto.numberOfStudents() == 0 && dto.averageStudentScore() == 0).hasSize(4);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
        void shouldReturnForbiddenForTutor() throws Exception {
            request.getList("/api/atlas/courses/" + course.getId() + "/course-competencies/course-progress", HttpStatus.FORBIDDEN, CourseCompetencyProgressDTO.class);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void shouldReturnForbiddenForStudent() throws Exception {
            request.getList("/api/atlas/courses/" + course.getId() + "/course-competencies/course-progress", HttpStatus.FORBIDDEN, CourseCompetencyProgressDTO.class);
        }
    }

    @Nested
    class PreAuthorize {

        private void testAllPreAuthorizeEditor() throws Exception {
            final var search = pageableSearchUtilService.configureCompetencySearch("", "", "", "");
            var result = request.getSearchResult("/api/atlas/course-competencies/for-import", HttpStatus.OK, CourseCompetencyResponseDTO.class,
                    pageableSearchUtilService.searchMapping(search));
            assertThat(result.getResultsOnPage()).isEmpty();
            assertThat(result.getNumberOfPages()).isZero();
            request.getList("/api/atlas/courses/" + course.getId() + "/course-competencies/course-progress", HttpStatus.FORBIDDEN, CourseCompetencyProgressDTO.class);

            // relations
            CompetencyRelation relation = new CompetencyRelation();
            relation.setHeadCompetency(courseCompetency);
            relation.setTailCompetency(courseCompetency);
            relation.setType(RelationType.EXTENDS);
            request.post("/api/atlas/courses/" + course.getId() + "/course-competencies/relations", CompetencyRelationDTO.of(relation), HttpStatus.FORBIDDEN);
            request.getSet("/api/atlas/courses/" + course.getId() + "/course-competencies/relations", HttpStatus.FORBIDDEN, CompetencyRelationDTO.class);
            request.delete("/api/atlas/courses/" + course.getId() + "/course-competencies/relations/1", HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
        void shouldFailAsTutor() throws Exception {
            this.testAllPreAuthorizeEditor();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void shouldFailAsStudent() throws Exception {
            this.testAllPreAuthorizeEditor();
        }
    }
}
