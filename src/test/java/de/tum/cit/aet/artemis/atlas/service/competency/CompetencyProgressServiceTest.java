package de.tum.cit.aet.artemis.atlas.service.competency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.core.context.SecurityContextHolder;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.atlas.domain.CompetencyProgressConfidenceReason;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyProgress;
import de.tum.cit.aet.artemis.atlas.dto.metrics.ExerciseProgressSnapshotDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryExerciseDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryLectureUnitDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryProgressDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryResultDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasterySubmissionCountDTO;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.test_repository.CompetencyProgressTestRepository;
import de.tum.cit.aet.artemis.atlas.test_repository.LearningPathTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitRepositoryApi;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

@ExtendWith(MockitoExtension.class)
class CompetencyProgressServiceTest {

    private static final long COMPETENCY_ID = 42L;

    private static final long USER_ID = 101L;

    private static final long COURSE_ID = 7L;

    @Mock
    private CompetencyProgressTestRepository competencyProgressRepository;

    @Mock
    private LearningPathTestRepository learningPathRepository;

    @Mock
    private CourseCompetencyRepository courseCompetencyRepository;

    @Mock
    private ResultTestRepository resultRepository;

    private CompetencyProgressService competencyProgressService;

    private Competency competency;

    private User user;

    @BeforeEach
    void setUp() {
        lenient().when(competencyProgressRepository.withProgressSnapshot(any(), any(), any())).thenCallRealMethod();
        competencyProgressService = new CompetencyProgressService(competencyProgressRepository, learningPathRepository, Optional.<LectureUnitRepositoryApi>empty(),
                courseCompetencyRepository, resultRepository);

        Course course = new Course();
        course.setId(COURSE_ID);
        competency = new Competency();
        competency.setId(COMPETENCY_ID);
        competency.setCourse(course);

        user = new User();
        user.setId(USER_ID);
        user.setLogin("student1");
    }

    @Test
    void chunksLearnersAndOnlyRefreshesThePathOncePerCourse() {
        var users = LongStream.rangeClosed(1, 513).mapToObj(User::new).toList();
        var other = new Competency();
        other.setId(COMPETENCY_ID + 1);
        other.setCourse(competency.getCourse());
        var ids = Set.of(COMPETENCY_ID, other.getId());
        when(courseCompetencyRepository.findCourseIdById(anyLong())).thenReturn(Optional.of(COURSE_ID));
        when(courseCompetencyRepository.findMasteryExercises(any()))
                .thenAnswer(call -> List.of(new MasteryExerciseDTO(call.<Set<Long>>getArgument(0).iterator().next(), 1, 10.0, null, false, 1.0, 1)));

        competencyProgressService.refreshForUsers(ids, users);

        verify(courseCompetencyRepository, times(6)).findMasteryResults(eq(Set.of(1L)), any());
        verify(competencyProgressRepository, times(6)).saveProgressBatch(anyLong(), any(), any());
        verify(learningPathRepository).refreshProgress(COURSE_ID, users.stream().map(User::getId).collect(Collectors.toSet()));
    }

    @Test
    void propagatesCommittedBatchesAndPreservesTheOriginalFailure() {
        var users = LongStream.rangeClosed(1, 257).mapToObj(User::new).toList();
        var committed = LongStream.rangeClosed(1, 256).boxed().collect(Collectors.toSet());
        var failure = new IllegalStateException("second batch failed");
        var pathFailure = new IllegalStateException("path failed");
        when(courseCompetencyRepository.findCourseIdById(COMPETENCY_ID)).thenReturn(Optional.of(COURSE_ID));
        when(competencyProgressRepository.saveProgressBatch(eq(COMPETENCY_ID), any(), any())).thenReturn(Set.of()).thenThrow(failure);
        doThrow(pathFailure).when(learningPathRepository).refreshProgress(COURSE_ID, committed);

        assertThatThrownBy(() -> competencyProgressService.refreshForUsers(Set.of(COMPETENCY_ID), users)).isSameAs(failure).hasSuppressedException(pathFailure);

        verify(learningPathRepository).refreshProgress(COURSE_ID, committed);
    }

    @Test
    void preservesRecencyAndCountsAttemptsIndependentlyOfCorrections() {
        var audit = Instant.parse("2026-01-10T00:00:00Z");
        var modified = audit.minusSeconds(30);
        var completion = ZonedDateTime.parse("2026-01-01T12:00Z");
        var users = Set.of(USER_ID);
        when(courseCompetencyRepository.findMasteryExercises(Set.of(COMPETENCY_ID))).thenReturn(List.of(new MasteryExerciseDTO(COMPETENCY_ID, 1, 3.0, null, true, 0.75, 1),
                new MasteryExerciseDTO(COMPETENCY_ID, 2, 10.0, null, false, 0.5, 1), new MasteryExerciseDTO(COMPETENCY_ID, 3, 10.0, null, false, 0.5, 1)));
        when(courseCompetencyRepository.findMasteryResults(Set.of(1L, 2L, 3L), users)).thenReturn(List.of(new MasteryResultDTO(USER_ID, 1, 87.0, modified, completion),
                new MasteryResultDTO(USER_ID, 2, 80.0, modified, completion), new MasteryResultDTO(USER_ID, 3, 50.0, null, completion)));
        when(courseCompetencyRepository.findMasterySubmissionCounts(Set.of(1L, 2L, 3L), users)).thenReturn(List.of(new MasterySubmissionCountDTO(USER_ID, 1, 4)));
        when(courseCompetencyRepository.findMasteryLectureUnits(Set.of(COMPETENCY_ID), users))
                .thenReturn(List.of(new MasteryLectureUnitDTO(COMPETENCY_ID, USER_ID, 9L, 0.5, true)));

        var input = CompetencyMasteryInputs.load(courseCompetencyRepository, Set.of(COMPETENCY_ID), users).get(COMPETENCY_ID).get(USER_ID);

        assertThat(input.exercises()).extracting(info -> info.lastModifiedDate()).containsExactlyInAnyOrder(modified, modified, completion.toInstant());
        assertThat(input.exercises()).filteredOn(info -> info.exerciseId() == 1).singleElement().satisfies(info -> {
            assertThat(info.lastPoints()).isEqualTo(2.6);
            assertThat(info.submissionCount()).isEqualTo(4);
        });
        assertThat(input.lectureUnits()).extracting(info -> info.completed()).containsExactly(true);
    }

    @Test
    void roundsHalfPointsConsistently() {
        prepareRoundingExample(List.of(31.0, 60.0, 99.0, 32.0), List.of(1.0, 1.0, 1.0, 1.0));

        // The same four scores straddle 55.5 in floating-point arithmetic.
        assertThat(competencyProgressService.updateCompetencyProgress(COMPETENCY_ID, user).getProgress()).isEqualTo(56);
    }

    @Test
    void emptyCompetencyIsMasteredWithNeutralConfidence() {
        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        var result = competencyProgressService.updateCompetencyProgress(COMPETENCY_ID, user);

        assertThat(result.getProgress()).isEqualTo(100);
        assertThat(result.getConfidence()).isEqualTo(1);
        assertThat(result.getConfidenceReason()).isEqualTo(CompetencyProgressConfidenceReason.NO_REASON);
        assertThat(CompetencyProgressService.getMastery(result)).isEqualTo(100);
    }

    @Test
    void preservesWeightedRoundingWhenUnweightedProgressIsFarFromATie() {
        prepareRoundingExample(List.of(65.0, 36.0, 92.0), List.of(1.0, 0.5, 0.5));

        // Unweighted progress is 64.333… in either order. The weighted value straddles 64.5.
        var higher = competencyProgressService.updateCompetencyProgress(COMPETENCY_ID, user);
        assertThat(higher.getProgress()).isEqualTo(64);
        assertThat(higher.getConfidence()).isEqualTo(1.25);
        assertThat(CompetencyProgressService.getMastery(higher)).isEqualTo(80);
    }

    private void prepareRoundingExample(List<Double> scores, List<Double> weights) {
        var time = Instant.parse("2026-01-03T00:00:00Z");
        var links = IntStream.range(0, scores.size()).mapToObj(i -> new MasteryExerciseDTO(COMPETENCY_ID, i + 1, 10.0, null, false, weights.get(i), 1)).toList();
        var rows = IntStream.range(0, scores.size()).mapToObj(i -> new MasteryResultDTO(USER_ID, i + 1, scores.get(i), time, null)).toList();
        var counts = IntStream.range(0, scores.size()).mapToObj(i -> new MasterySubmissionCountDTO(USER_ID, i + 1, 1)).toList();
        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        when(courseCompetencyRepository.findMasteryExercises(Set.of(COMPETENCY_ID))).thenReturn(links);
        when(courseCompetencyRepository.findMasteryResults(any(), any())).thenReturn(rows);
        when(courseCompetencyRepository.findMasterySubmissionCounts(any(), any())).thenReturn(counts);
    }

    private MasteryProgressDTO prior(Instant timestamp) {
        return new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 25.0, 1.0, null, timestamp);
    }

    @Test
    void reconcilesAnUndoThatLeftTheStoredValueUnchangedDuringCalculation() {
        var users = Set.of(USER_ID);
        var original = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 0.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.EPOCH);
        var published = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 100.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.now());
        when(courseCompetencyRepository.findCourseIdById(COMPETENCY_ID)).thenReturn(Optional.of(COURSE_ID));
        when(competencyProgressRepository.findProgressForRefresh(Set.of(COMPETENCY_ID), users)).thenReturn(List.of(original)).thenReturn(List.of(published));
        // A newer refresh already saw the undo. It had nothing to write because the original row still showed zero.
        when(courseCompetencyRepository.findMasteryLectureUnits(Set.of(COMPETENCY_ID), users)).thenReturn(List.of(new MasteryLectureUnitDTO(COMPETENCY_ID, USER_ID, 9L, 1.0, true)))
                .thenReturn(List.of(new MasteryLectureUnitDTO(COMPETENCY_ID, USER_ID, 9L, 1.0, false)));

        competencyProgressService.refreshForUsers(Set.of(COMPETENCY_ID), List.of(user));

        verify(competencyProgressRepository).saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of(USER_ID, original)), argThat(batch -> batch.get(USER_ID).getProgress() == 100.0));
        verify(competencyProgressRepository).saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of(USER_ID, published)), argThat(batch -> batch.get(USER_ID).getProgress() == 0.0));
    }

    @Test
    void reconcilesACompletionThatArrivesDuringTheUndoRetry() {
        var users = Set.of(USER_ID);
        var original = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 0.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.EPOCH);
        var published = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 100.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.now());
        var undone = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 0.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.now());
        when(courseCompetencyRepository.findCourseIdById(COMPETENCY_ID)).thenReturn(Optional.of(COURSE_ID));
        when(competencyProgressRepository.findProgressForRefresh(Set.of(COMPETENCY_ID), users)).thenReturn(List.of(original)).thenReturn(List.of(published))
                .thenReturn(List.of(undone));
        // The learner completes the unit again while the undo retry still sees 100, so the second completion writes nothing.
        when(courseCompetencyRepository.findMasteryLectureUnits(Set.of(COMPETENCY_ID), users)).thenReturn(List.of(new MasteryLectureUnitDTO(COMPETENCY_ID, USER_ID, 9L, 1.0, true)))
                .thenReturn(List.of(new MasteryLectureUnitDTO(COMPETENCY_ID, USER_ID, 9L, 1.0, false)))
                .thenReturn(List.of(new MasteryLectureUnitDTO(COMPETENCY_ID, USER_ID, 9L, 1.0, false)))
                .thenReturn(List.of(new MasteryLectureUnitDTO(COMPETENCY_ID, USER_ID, 9L, 1.0, true)));

        competencyProgressService.refreshForUsers(Set.of(COMPETENCY_ID), List.of(user));

        verify(competencyProgressRepository).saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of(USER_ID, original)), argThat(batch -> batch.get(USER_ID).getProgress() == 100.0));
        verify(competencyProgressRepository).saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of(USER_ID, published)), argThat(batch -> batch.get(USER_ID).getProgress() == 0.0));
        verify(competencyProgressRepository).saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of(USER_ID, undone)), argThat(batch -> batch.get(USER_ID).getProgress() == 100.0));
    }

    @Test
    void reportsAnotherUndoDuringTheFinalCorrectionWithoutPublishingItToThePath() {
        simulateRepeatedUndo();
        when(courseCompetencyRepository.findCourseIdById(anyLong())).thenReturn(Optional.of(COURSE_ID));
        var users = LongStream.rangeClosed(1, 257).mapToObj(User::new).toList();
        var unaffected = LongStream.rangeClosed(1, 257).filter(id -> id != USER_ID).boxed().collect(Collectors.toSet());

        assertThatThrownBy(() -> competencyProgressService.refreshForUsers(Set.of(COMPETENCY_ID, COMPETENCY_ID + 1), users)).isInstanceOf(ConcurrencyFailureException.class);

        // A conflict must not block a peer in the same batch, the final batch or another competency.
        verify(competencyProgressRepository).saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of()), argThat(values -> values.keySet().equals(Set.of(257L))));
        verify(competencyProgressRepository, times(2)).saveProgressBatch(eq(COMPETENCY_ID + 1), any(), any());
        verify(learningPathRepository).refreshProgress(COURSE_ID, unaffected);
        verify(learningPathRepository, never()).refreshProgress(anyLong(), argThat(ids -> ids.contains(USER_ID)));
    }

    @Test
    void returnsTheLastCalculatedProgressWithoutPublishingAnUnstableRow() {
        simulateRepeatedUndo();

        var progress = competencyProgressService.updateProgressForLearningPath(Set.of(competency), user);

        assertThat(progress.get(COMPETENCY_ID).getProgress()).isZero();
        verify(competencyProgressRepository, times(3)).saveProgressBatch(eq(COMPETENCY_ID), any(), any());
        verify(learningPathRepository, never()).refreshProgress(anyLong(), any());
    }

    private void simulateRepeatedUndo() {
        var original = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 0.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.EPOCH);
        var published = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 100.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.now());
        var undone = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 0.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.now());
        when(competencyProgressRepository.findProgressForRefresh(eq(Set.of(COMPETENCY_ID)), argThat(ids -> ids != null && ids.contains(USER_ID)))).thenReturn(List.of(original))
                .thenReturn(List.of(published)).thenReturn(List.of(undone));
        var complete = List.of(new MasteryLectureUnitDTO(COMPETENCY_ID, USER_ID, 9L, 1.0, true));
        var incomplete = List.of(new MasteryLectureUnitDTO(COMPETENCY_ID, USER_ID, 9L, 1.0, false));
        // Each read agrees with the last post-commit check, but the input changes again before the write commits.
        when(courseCompetencyRepository.findMasteryLectureUnits(eq(Set.of(COMPETENCY_ID)), argThat(ids -> ids != null && ids.contains(USER_ID)))).thenReturn(complete)
                .thenReturn(incomplete).thenReturn(incomplete).thenReturn(complete).thenReturn(complete).thenReturn(incomplete);
    }

    @Test
    void scoreWriterRecomputesProgressImmediatelyAfterLinkRefresh() {
        var exercise = new TextExercise();
        exercise.setId(11L);
        var users = Set.of(USER_ID);
        var recent = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 0.0, 0.0, null, Instant.now());
        when(courseCompetencyRepository.findAllIdsByLearningObject(exercise)).thenReturn(Set.of(COMPETENCY_ID));
        when(courseCompetencyRepository.findCourseIdById(COMPETENCY_ID)).thenReturn(Optional.of(COURSE_ID));
        when(competencyProgressRepository.findProgressForRefresh(Set.of(COMPETENCY_ID), users)).thenReturn(List.of(recent));
        when(courseCompetencyRepository.findMasteryExercises(Set.of(COMPETENCY_ID))).thenReturn(List.of(new MasteryExerciseDTO(COMPETENCY_ID, 11, 10.0, null, false, 1.0, 1)));
        when(courseCompetencyRepository.findMasteryResults(Set.of(11L), users)).thenReturn(List.of(new MasteryResultDTO(USER_ID, 11, 80.0, Instant.now(), ZonedDateTime.now())));

        competencyProgressService.updateProgressByLearningObjectSync(exercise, Set.of(user));

        verify(competencyProgressRepository).saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of(USER_ID, recent)), argThat(values -> values.get(USER_ID).getProgress() == 80.0));
        verify(learningPathRepository).refreshProgress(COURSE_ID, users);
    }

    @Test
    void scoreWriterRecalculatesWhenAConcurrentLinkRefreshCommitsZeroFirst() {
        var exercise = new TextExercise();
        exercise.setId(11L);
        var users = Set.of(USER_ID);
        var recent = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 0.0, 0.0, null, Instant.now());
        when(courseCompetencyRepository.findAllIdsByLearningObject(exercise)).thenReturn(Set.of(COMPETENCY_ID));
        when(courseCompetencyRepository.findCourseIdById(COMPETENCY_ID)).thenReturn(Optional.of(COURSE_ID));
        when(competencyProgressRepository.findProgressForRefresh(Set.of(COMPETENCY_ID), users)).thenReturn(List.of(prior(Instant.EPOCH))).thenReturn(List.of(recent));
        when(competencyProgressRepository.saveProgressBatch(eq(COMPETENCY_ID), any(), any())).thenReturn(users).thenReturn(Set.of());
        when(courseCompetencyRepository.findMasteryExercises(Set.of(COMPETENCY_ID))).thenReturn(List.of(new MasteryExerciseDTO(COMPETENCY_ID, 11, 10.0, null, false, 1.0, 1)));
        when(courseCompetencyRepository.findMasteryResults(Set.of(11L), users)).thenReturn(List.of(new MasteryResultDTO(USER_ID, 11, 80.0, Instant.now(), ZonedDateTime.now())))
                .thenReturn(List.of(new MasteryResultDTO(USER_ID, 11, 90.0, Instant.now(), ZonedDateTime.now())));

        competencyProgressService.updateProgressByLearningObjectSync(exercise, Set.of(user));

        verify(competencyProgressRepository).saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of(USER_ID, recent)), argThat(values -> values.get(USER_ID).getProgress() == 90.0));
        verify(learningPathRepository).refreshProgress(COURSE_ID, users);
    }

    @Test
    void refreshesRetainedLinksWhenPublishedAssessmentsArePostponed() {
        var exercise = new TextExercise();
        exercise.setCompetencyLinks(Set.of(new CompetencyExerciseLink(competency, exercise, 1)));
        var released = ExerciseProgressSnapshotDTO.of(exercise);
        exercise.setAssessmentDueDate(ZonedDateTime.now().plusDays(1));
        assertThat(released.changedLinks(exercise)).containsExactly(COMPETENCY_ID);

        var withheld = ExerciseProgressSnapshotDTO.of(exercise);
        exercise.setAssessmentDueDate(ZonedDateTime.now().plusDays(2));
        assertThat(withheld.changedLinks(exercise)).isEmpty();
    }

    @Test
    void refreshesRetainedLinksOnlyWhenTheirContributionChanges() {
        var exercise = new TextExercise();
        exercise.setMaxPoints(10.0);
        var link = new CompetencyExerciseLink(competency, exercise, 1);
        exercise.setCompetencyLinks(Set.of(link));
        var original = ExerciseProgressSnapshotDTO.of(exercise);

        try {
            exercise.setTitle("Edited title");
            competencyProgressService.updateProgressForUpdatedExerciseAsync(original, exercise);
            verify(competencyProgressRepository, never()).findUserIdsWithProgressByCompetencyId(anyLong());

            link.setWeight(0.5);
            competencyProgressService.updateProgressForUpdatedExerciseAsync(original, exercise);
            link.setWeight(1);
            exercise.setMaxPoints(20.0);
            competencyProgressService.updateProgressForUpdatedExerciseAsync(original, exercise);
            exercise.setMaxPoints(10.0);
            exercise.setDifficulty(DifficultyLevel.HARD);
            competencyProgressService.updateProgressForUpdatedExerciseAsync(original, exercise);
        }
        finally {
            SecurityContextHolder.clearContext();
        }

        verify(competencyProgressRepository, times(3)).findUserIdsWithProgressByCompetencyId(COMPETENCY_ID);
        verify(resultRepository, never()).findStudentIdsWithEligibleResults(anyLong());
    }

    @Test
    void refreshesExistingProgressAndNewParticipantsOnceAndSkipsDeletedRows() {
        var exercise = new TextExercise();
        exercise.setId(123L);
        exercise.setCompetencyLinks(Set.of(new CompetencyExerciseLink(competency, exercise, 1)));
        var row = prior(Instant.now());
        when(resultRepository.findStudentIdsWithEligibleResults(exercise.getId())).thenReturn(Set.of(USER_ID, 102L));
        when(competencyProgressRepository.findUserIdsWithProgressByCompetencyId(COMPETENCY_ID)).thenReturn(Set.of(USER_ID, 103L));
        when(courseCompetencyRepository.findCourseIdById(COMPETENCY_ID)).thenReturn(Optional.of(COURSE_ID));
        // Cleanup removed learner 103 between the ID query and the first batch.
        when(competencyProgressRepository.findProgressForRefresh(Set.of(COMPETENCY_ID), Set.of(USER_ID, 102L, 103L))).thenReturn(List.of(row));

        try {
            competencyProgressService.updateProgressForUpdatedLearningObjectAsyncWithOriginalCompetencyIds(Set.of(), exercise);
        }
        finally {
            SecurityContextHolder.clearContext();
        }

        verify(competencyProgressRepository).saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of(USER_ID, row)), argThat(batch -> batch.keySet().equals(Set.of(USER_ID))));
        verify(competencyProgressRepository).saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of()), argThat(batch -> batch.keySet().equals(Set.of(102L))));
        verify(learningPathRepository).refreshProgress(COURSE_ID, Set.of(USER_ID, 102L));
    }

    @Test
    void returnsTheConcurrentRefreshWithoutPropagatingStaleProgress() {
        var winner = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 80.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.now());
        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        when(competencyProgressRepository.findProgressForRefresh(Set.of(COMPETENCY_ID), Set.of(USER_ID))).thenReturn(List.of(prior(Instant.EPOCH)))
                .thenReturn(List.of(prior(Instant.now()))).thenReturn(List.of(winner));
        when(competencyProgressRepository.saveProgressBatch(eq(COMPETENCY_ID), any(), any())).thenReturn(Set.of(USER_ID));

        var result = competencyProgressService.updateCompetencyProgress(COMPETENCY_ID, user);

        assertThat(result.getProgress()).isEqualTo(80.0);
        verify(learningPathRepository, never()).refreshProgress(anyLong(), any());
    }

    @Test
    void skipsCalculationsForRecentlyRefreshedRead() {
        when(competencyProgressRepository.findProgressForRefresh(Set.of(COMPETENCY_ID), Set.of(USER_ID))).thenReturn(List.of(prior(Instant.now())));
        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        var result = competencyProgressService.updateCompetencyProgress(COMPETENCY_ID, user);
        assertThat(result.getProgress()).isEqualTo(25.0);
        verify(courseCompetencyRepository, never()).findMasteryExercises(any());
        verify(courseCompetencyRepository, never()).findMasteryLectureUnits(any(), any());
        verify(competencyProgressRepository, never()).saveProgressBatch(anyLong(), any(), any());
        verify(learningPathRepository, never()).refreshProgress(anyLong(), eq(Set.of(USER_ID)));
    }

    @Test
    void skipsEmptyPathAndRechecksOnlyMatchingStaleRowsTogether() {
        assertThat(competencyProgressService.updateProgressForLearningPath(Set.of(), user)).isEmpty();
        var recent = new Competency();
        recent.setId(43L);
        recent.setCourse(competency.getCourse());
        var other = new Competency();
        other.setId(44L);
        other.setCourse(competency.getCourse());
        var fresh = new MasteryProgressDTO(43, USER_ID, 27.0, 1.0, null, Instant.now());
        var old = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 100.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.EPOCH);
        var unchanged = new MasteryProgressDTO(44, USER_ID, 100.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.EPOCH);
        var stale = Set.of(COMPETENCY_ID, 44L);
        var users = Set.of(USER_ID);
        when(competencyProgressRepository.findProgressForRefresh(Set.of(COMPETENCY_ID, 43L, 44L), users)).thenReturn(List.of(old, fresh, unchanged));
        when(competencyProgressRepository.findProgressForRefresh(stale, users)).thenReturn(List.of(unchanged, old));

        var results = competencyProgressService.updateProgressForLearningPath(Set.of(competency, recent, other), user);

        assertThat(results.get(43L).getProgress()).isEqualTo(27);
        assertThat(results.get(44L).getProgress()).isEqualTo(100);
        verify(courseCompetencyRepository).findMasteryExercises(stale);
        verify(courseCompetencyRepository).findMasteryLectureUnits(stale, users);
        verify(competencyProgressRepository).findProgressForRefresh(stale, users);
        verify(competencyProgressRepository, never()).saveProgressBatch(anyLong(), any(), any());
        verify(learningPathRepository).refreshProgress(COURSE_ID, users);
    }

    @Test
    void verifiesChangedCompetenciesTogetherAndRetriesOnlyTheUndoneCompletion() {
        var other = new Competency();
        other.setId(43L);
        other.setCourse(competency.getCourse());
        var ids = Set.of(COMPETENCY_ID, other.getId());
        var users = Set.of(USER_ID);
        var before = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 0.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.EPOCH);
        var second = new MasteryProgressDTO(other.getId(), USER_ID, 0.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.EPOCH);
        var published = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 100.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.now());
        when(competencyProgressRepository.findProgressForRefresh(ids, users)).thenReturn(List.of(before, second));
        when(competencyProgressRepository.findProgressForRefresh(Set.of(COMPETENCY_ID), users)).thenReturn(List.of(published));
        var completed = new MasteryLectureUnitDTO(COMPETENCY_ID, USER_ID, 9L, 1.0, true);
        var undone = new MasteryLectureUnitDTO(COMPETENCY_ID, USER_ID, 9L, 1.0, false);
        var retained = new MasteryLectureUnitDTO(other.getId(), USER_ID, 10L, 1.0, true);
        when(courseCompetencyRepository.findMasteryLectureUnits(ids, users)).thenReturn(List.of(completed, retained)).thenReturn(List.of(undone, retained));
        when(courseCompetencyRepository.findMasteryLectureUnits(Set.of(COMPETENCY_ID), users)).thenReturn(List.of(undone));

        var results = competencyProgressService.updateProgressForLearningPath(Set.of(competency, other), user);

        assertThat(results.get(COMPETENCY_ID).getProgress()).isZero();
        assertThat(results.get(other.getId()).getProgress()).isEqualTo(100);
        verify(courseCompetencyRepository, times(2)).findMasteryLectureUnits(ids, users);
        verify(competencyProgressRepository).saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of(USER_ID, published)), any());
        verify(competencyProgressRepository).saveProgressBatch(eq(other.getId()), any(), any());
    }

    @Test
    void rechecksANewLectureRowAfterTheLinkWasRemovedDuringTheInsert() {
        when(courseCompetencyRepository.findMasteryLectureUnits(Set.of(COMPETENCY_ID), Set.of(USER_ID)))
                .thenReturn(List.of(new MasteryLectureUnitDTO(COMPETENCY_ID, USER_ID, 9L, 1.0, false))).thenReturn(List.of());

        assertFirstInsertCorrectedAfterUnlink();
    }

    @Test
    void rechecksTheFirstExerciseRowWhenItsOnlyExerciseIsUnlinked() {
        when(courseCompetencyRepository.findMasteryExercises(Set.of(COMPETENCY_ID))).thenReturn(List.of(new MasteryExerciseDTO(COMPETENCY_ID, 9L, 10.0, null, false, 1.0, 1)))
                .thenReturn(List.of());

        assertFirstInsertCorrectedAfterUnlink();
    }

    private void assertFirstInsertCorrectedAfterUnlink() {
        // Removing the only incomplete item leaves the competency empty and therefore complete.
        var ids = Set.of(COMPETENCY_ID);
        var users = Set.of(USER_ID);
        var published = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 0.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.now());
        when(competencyProgressRepository.findProgressForRefresh(ids, users)).thenReturn(List.of()).thenReturn(List.of(published));
        // Capture at write time because reconciliation replaces the value in the batch map.
        var writes = new ArrayList<Double>();
        when(competencyProgressRepository.saveProgressBatch(eq(COMPETENCY_ID), any(), any())).thenAnswer(call -> {
            Map<Long, CompetencyProgress> values = call.getArgument(2);
            writes.add(values.get(USER_ID).getProgress());
            return Set.of();
        });

        var results = competencyProgressService.updateProgressForLearningPath(Set.of(competency), user);

        assertThat(writes).containsExactly(0.0, 100.0);
        assertThat(results.get(COMPETENCY_ID).getProgress()).isEqualTo(100.0);
        var order = inOrder(competencyProgressRepository, learningPathRepository);
        order.verify(competencyProgressRepository).saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of()), any());
        order.verify(competencyProgressRepository).saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of(USER_ID, published)),
                argThat(values -> values.get(USER_ID).getProgress() == 100.0));
        order.verify(learningPathRepository).refreshProgress(COURSE_ID, users);
    }

    @Test
    void repairsTheNextCompetencyEvenIfTheFirstCorrectionFails() {
        var other = new Competency();
        other.setId(COMPETENCY_ID + 1);
        other.setCourse(competency.getCourse());
        var ids = Set.of(COMPETENCY_ID, other.getId());
        var users = Set.of(USER_ID);
        var before = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 0.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.EPOCH);
        var second = new MasteryProgressDTO(other.getId(), USER_ID, 0.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.EPOCH);
        var published = new MasteryProgressDTO(other.getId(), USER_ID, 100.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.now());
        var failure = new IllegalStateException("first correction failed");
        when(competencyProgressRepository.findProgressForRefresh(ids, users)).thenReturn(List.of(before, second));
        when(competencyProgressRepository.findProgressForRefresh(Set.of(COMPETENCY_ID), users)).thenThrow(failure);
        when(competencyProgressRepository.findProgressForRefresh(Set.of(other.getId()), users)).thenReturn(List.of(published));
        var undone = new MasteryLectureUnitDTO(COMPETENCY_ID, USER_ID, 9L, 1.0, false);
        var otherUndone = new MasteryLectureUnitDTO(other.getId(), USER_ID, 10L, 1.0, false);
        when(courseCompetencyRepository.findMasteryLectureUnits(ids, users)).thenReturn(List.of()).thenReturn(List.of(undone, otherUndone));
        when(courseCompetencyRepository.findMasteryLectureUnits(Set.of(other.getId()), users)).thenReturn(List.of(otherUndone));

        assertThatThrownBy(() -> competencyProgressService.updateProgressForLearningPath(new LinkedHashSet<>(List.of(competency, other)), user)).isSameAs(failure);

        verify(competencyProgressRepository).saveProgressBatch(eq(other.getId()), eq(Map.of(USER_ID, published)), argThat(values -> values.get(USER_ID).getProgress() == 0.0));
        verify(learningPathRepository, never()).refreshProgress(anyLong(), any());
    }

    @Test
    void keepsThePathUnchangedWhenAnInsertFailsAfterAnIndependentCorrection() {
        var missing = new Competency();
        missing.setId(COMPETENCY_ID - 1);
        missing.setCourse(competency.getCourse());
        var ids = Set.of(missing.getId(), COMPETENCY_ID);
        var users = Set.of(USER_ID);
        var before = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 0.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.EPOCH);
        var published = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 100.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.now());
        when(competencyProgressRepository.findProgressForRefresh(ids, users)).thenReturn(List.of(before));
        when(competencyProgressRepository.findProgressForRefresh(Set.of(COMPETENCY_ID), users)).thenReturn(List.of(published));
        // The post-commit check must repair an undo even when the independent insert fails.
        when(courseCompetencyRepository.findMasteryLectureUnits(ids, users)).thenReturn(List.of(new MasteryLectureUnitDTO(COMPETENCY_ID, USER_ID, 9L, 1.0, true)));
        when(courseCompetencyRepository.findMasteryLectureUnits(Set.of(COMPETENCY_ID), users))
                .thenReturn(List.of(new MasteryLectureUnitDTO(COMPETENCY_ID, USER_ID, 9L, 1.0, false)));
        var failure = new IllegalStateException("insert failed");
        when(competencyProgressRepository.saveProgressBatch(eq(COMPETENCY_ID), any(), any())).thenReturn(Set.of());
        when(competencyProgressRepository.saveProgressBatch(eq(missing.getId()), eq(Map.of()), any())).thenThrow(failure);

        assertThatThrownBy(() -> competencyProgressService.updateProgressForLearningPath(new LinkedHashSet<>(List.of(missing, competency)), user)).isSameAs(failure);

        verify(competencyProgressRepository).saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of(USER_ID, published)), argThat(batch -> batch.get(USER_ID).getProgress() == 0.0));
        verify(learningPathRepository, never()).refreshProgress(eq(COURSE_ID), argThat(idsToRefresh -> idsToRefresh.contains(USER_ID)));
    }

    @Test
    void reconcilesConcurrentChangeDuringPathRecheck() {
        var original = new MasteryProgressDTO(COMPETENCY_ID, USER_ID, 100.0, 1.0, CompetencyProgressConfidenceReason.NO_REASON, Instant.EPOCH);
        var winner = prior(Instant.now());
        var users = Set.of(USER_ID);
        when(competencyProgressRepository.findProgressForRefresh(Set.of(COMPETENCY_ID), users)).thenReturn(List.of(original)).thenReturn(List.of(winner));
        when(competencyProgressRepository.saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of(USER_ID, original)), any())).thenReturn(users);
        when(courseCompetencyRepository.findMasteryExercises(Set.of(COMPETENCY_ID))).thenReturn(List.of())
                .thenReturn(List.of(new MasteryExerciseDTO(COMPETENCY_ID, 1, 10.0, null, false, 1.0, 1)));

        var result = competencyProgressService.updateProgressForLearningPath(Set.of(competency), user).get(COMPETENCY_ID);

        assertThat(result.getProgress()).isZero();
        verify(competencyProgressRepository).saveProgressBatch(COMPETENCY_ID, Map.of(USER_ID, winner), Map.of(USER_ID, result));
    }

    @Test
    void isolatesDuplicateInsertWithoutDroppingTheOtherLearner() {
        var other = new User(USER_ID + 1);
        when(courseCompetencyRepository.findCourseIdById(COMPETENCY_ID)).thenReturn(Optional.of(COURSE_ID));
        // The batch rolls back. The competing row is gone by the time the single insert is reconciled.
        when(competencyProgressRepository.saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of()), argThat(values -> values.containsKey(USER_ID))))
                .thenThrow(new DuplicateKeyException("duplicate key"));

        competencyProgressService.refreshForUsers(Set.of(COMPETENCY_ID), List.of(user, other));

        verify(competencyProgressRepository).saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of()), argThat(values -> values.keySet().equals(Set.of(other.getId()))));
        verify(competencyProgressRepository).findProgressForRefresh(Set.of(COMPETENCY_ID), Set.of(USER_ID));
        verify(learningPathRepository).refreshProgress(COURSE_ID, Set.of(other.getId()));
    }

    @Test
    void propagatesNonDuplicateInsertFailuresSoTheSchedulerCanReplayThePage() {
        var failure = new DataIntegrityViolationException("invalid progress");
        when(courseCompetencyRepository.findCourseIdById(COMPETENCY_ID)).thenReturn(Optional.of(COURSE_ID));
        when(competencyProgressRepository.saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of()), any())).thenThrow(failure);

        assertThatThrownBy(() -> competencyProgressService.refreshForUsers(Set.of(COMPETENCY_ID), Set.of(user))).isSameAs(failure);
        verify(learningPathRepository, never()).refreshProgress(anyLong(), any());
    }

    @Test
    void propagatesIntegrityFailuresOnExistingProgress() {
        var previous = prior(Instant.EPOCH);
        var failure = new DataIntegrityViolationException("failed update");
        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        when(competencyProgressRepository.findProgressForRefresh(Set.of(COMPETENCY_ID), Set.of(USER_ID))).thenReturn(List.of(previous));
        when(competencyProgressRepository.saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of(USER_ID, previous)), any())).thenThrow(failure);

        assertThatThrownBy(() -> competencyProgressService.updateCompetencyProgress(COMPETENCY_ID, user)).isSameAs(failure);
        verify(learningPathRepository, never()).refreshProgress(anyLong(), any());
    }

    @Test
    void shouldReconcileConcurrentProgressCreationWithoutDroppingTheUpdate() {
        var winner = prior(Instant.now());
        when(competencyProgressRepository.findProgressForRefresh(Set.of(COMPETENCY_ID), Set.of(USER_ID))).thenReturn(List.of()).thenReturn(List.of(winner));
        when(competencyProgressRepository.saveProgressBatch(eq(COMPETENCY_ID), eq(Map.of()), any())).thenThrow(new DuplicateKeyException("duplicate key"));
        when(courseCompetencyRepository.findMasteryExercises(Set.of(COMPETENCY_ID))).thenReturn(List.of(new MasteryExerciseDTO(COMPETENCY_ID, 1, 10.0, null, false, 1.0, 1)));
        var newer = new MasteryResultDTO(USER_ID, 1, 80, Instant.now(), null);
        when(courseCompetencyRepository.findMasteryResults(Set.of(1L), Set.of(USER_ID))).thenReturn(List.of()).thenReturn(List.of(newer));

        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        var result = competencyProgressService.updateCompetencyProgress(COMPETENCY_ID, user);

        assertThat(result.getProgress()).isEqualTo(80.0);
        verify(competencyProgressRepository).saveProgressBatch(COMPETENCY_ID, Map.of(USER_ID, winner), Map.of(USER_ID, result));
        verify(courseCompetencyRepository, times(3)).findMasteryResults(Set.of(1L), Set.of(USER_ID));
        verify(learningPathRepository).refreshProgress(COURSE_ID, Set.of(USER_ID));
    }

    @Test
    void shouldSkipPersistenceWhenTheRowVanishedDuringReconciliation() {
        when(competencyProgressRepository.saveProgressBatch(eq(COMPETENCY_ID), any(), any())).thenReturn(Set.of(USER_ID));

        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
        var result = competencyProgressService.updateCompetencyProgress(COMPETENCY_ID, user);

        assertThat(result.getProgress()).isEqualTo(100.0);
        verify(competencyProgressRepository).saveProgressBatch(eq(COMPETENCY_ID), any(), any());
        verify(learningPathRepository, never()).refreshProgress(anyLong(), eq(Set.of(USER_ID)));
    }
}
