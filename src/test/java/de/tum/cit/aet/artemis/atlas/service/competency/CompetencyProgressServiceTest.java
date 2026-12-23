package de.tum.cit.aet.artemis.atlas.service.competency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.context.SecurityContextHolder;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.service.ParticipantScoreService;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyProgress;
import de.tum.cit.aet.artemis.atlas.dto.metrics.CompetencyExerciseMasteryCalculationDTO;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.service.learningpath.LearningPathService;
import de.tum.cit.aet.artemis.atlas.test_repository.CompetencyProgressTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitRepositoryApi;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * Unit tests for the concurrency handling in {@link CompetencyProgressService#updateCompetencyProgress}.
 * <p>
 * {@code updateCompetencyProgress} does a non-atomic find-then-insert. Several {@code @Async} progress updates
 * for the SAME (competency, user) can run in parallel (e.g. two quick lecture-unit completions, or a completion
 * racing an exercise submission). Each finds no existing progress row, so each inserts one and the second insert
 * violates the {@code competency_user} primary key.
 * <p>
 * On that conflict the losing thread reconciles via a single idempotent UPDATE
 * ({@link CompetencyProgressTestRepository#updateProgressAndConfidence}) rather than swallowing the exception. These
 * tests verify it does not propagate the exception, re-applies (does not drop) the freshly computed progress, and
 * — crucially — does not resurrect a row that was concurrently deleted (zero rows updated → skip, no learning-path
 * propagation).
 */
@ExtendWith(MockitoExtension.class)
class CompetencyProgressServiceTest {

    private static final long COMPETENCY_ID = 42L;

    private static final long USER_ID = 101L;

    private static final long COURSE_ID = 7L;

    @Mock
    private CompetencyProgressTestRepository competencyProgressRepository;

    @Mock
    private LearningPathService learningPathService;

    @Mock
    private ParticipantScoreService participantScoreService;

    @Mock
    private ResultTestRepository resultRepository;

    @Mock
    private CourseCompetencyRepository courseCompetencyRepository;

    private CompetencyProgressService competencyProgressService;

    private Competency competency;

    private User user;

    @BeforeEach
    void setUp() {
        competencyProgressService = new CompetencyProgressService(competencyProgressRepository, learningPathService, participantScoreService,
                Optional.<LectureUnitRepositoryApi>empty(), courseCompetencyRepository, resultRepository);

        Course course = new Course();
        course.setId(COURSE_ID);
        competency = new Competency();
        competency.setId(COMPETENCY_ID);
        competency.setCourse(course);

        user = new User();
        user.setId(USER_ID);
        user.setLogin("student1");

        when(courseCompetencyRepository.findById(COMPETENCY_ID)).thenReturn(Optional.of(competency));
    }

    @Test
    void scoreWriterRecomputesProgressImmediatelyAfterLinkRefresh() {
        var exercise = new TextExercise();
        exercise.setId(11L);
        var recent = spy(new CompetencyProgress());
        recent.setProgress(0.0);
        var modified = Instant.now();
        when(recent.getLastModifiedDate()).thenReturn(modified);
        when(competencyProgressRepository.findByCompetencyIdAndUserId(COMPETENCY_ID, USER_ID)).thenReturn(Optional.of(recent));
        when(courseCompetencyRepository.findAllIdsByLearningObject(exercise)).thenReturn(Set.of(COMPETENCY_ID));
        var score = new CompetencyExerciseMasteryCalculationDTO(exercise.getId(), 10.0, DifficultyLevel.MEDIUM, false, 1.0, 80.0, 8.0, Instant.now(), 1);
        when(courseCompetencyRepository.findAllExerciseInfoByCompetencyIdAndUser(COMPETENCY_ID, user)).thenReturn(Set.of(score));

        // The ordinary refresh still coalesces repeated events within one second.
        when(competencyProgressRepository.updateProgressAndConfidence(eq(COMPETENCY_ID), eq(USER_ID), eq(80.0), any(), any(), any(), eq(modified))).thenReturn(1);

        assertThat(competencyProgressService.updateCompetencyProgress(COMPETENCY_ID, user).getProgress()).isZero();
        verify(competencyProgressRepository, never()).save(any());

        competencyProgressService.updateProgressByLearningObjectSync(exercise, Set.of(user));

        verify(competencyProgressRepository).updateProgressAndConfidence(eq(COMPETENCY_ID), eq(USER_ID), eq(80.0), any(), any(), any(), eq(modified));
        assertThat(recent.getProgress()).isZero();
        verify(learningPathService).updateLearningPathProgress(COURSE_ID, USER_ID);
    }

    @Test
    void scoreWriterRecalculatesWhenAConcurrentLinkRefreshCommitsZeroFirst() {
        var exercise = new TextExercise();
        exercise.setId(11L);
        var original = new CompetencyProgress();
        var linked = spy(new CompetencyProgress());
        var modified = Instant.now();
        when(linked.getLastModifiedDate()).thenReturn(modified);
        when(competencyProgressRepository.findByCompetencyIdAndUserId(COMPETENCY_ID, USER_ID)).thenReturn(Optional.of(original)).thenReturn(Optional.of(linked));
        when(courseCompetencyRepository.findAllIdsByLearningObject(exercise)).thenReturn(Set.of(COMPETENCY_ID));
        var score = new CompetencyExerciseMasteryCalculationDTO(exercise.getId(), 10.0, DifficultyLevel.MEDIUM, false, 1.0, 80.0, 8.0, Instant.now(), 1);
        var newer = new CompetencyExerciseMasteryCalculationDTO(exercise.getId(), 10.0, DifficultyLevel.MEDIUM, false, 1.0, 90.0, 9.0, Instant.now(), 1);
        when(courseCompetencyRepository.findAllExerciseInfoByCompetencyIdAndUser(COMPETENCY_ID, user)).thenReturn(Set.of(score)).thenReturn(Set.of(newer));
        when(competencyProgressRepository.updateProgressAndConfidence(eq(COMPETENCY_ID), eq(USER_ID), any(), any(), any(), any(), any())).thenReturn(0, 1);

        competencyProgressService.updateProgressByLearningObjectSync(exercise, Set.of(user));

        verify(competencyProgressRepository).updateProgressAndConfidence(eq(COMPETENCY_ID), eq(USER_ID), eq(90.0), any(), any(), any(), eq(modified));
        verify(courseCompetencyRepository, times(2)).findAllExerciseInfoByCompetencyIdAndUser(COMPETENCY_ID, user);
        verify(learningPathService).updateLearningPathProgress(COURSE_ID, USER_ID);
    }

    @Test
    void refreshesExistingProgressAndNewParticipantsOnceAndSkipsDeletedRows() {
        var exercise = new TextExercise();
        exercise.setId(123L);
        exercise.setCompetencyLinks(Set.of(new CompetencyExerciseLink(competency, exercise, 1)));
        var newParticipant = new User(102L);
        long deletedUserId = 103L;
        var progress = new CompetencyProgress();
        progress.setUser(user);
        progress.setCompetency(competency);
        when(resultRepository.findStudentIdsWithEligibleResults(exercise.getId())).thenReturn(Set.of(USER_ID, newParticipant.getId()));
        when(competencyProgressRepository.findUserIdsWithProgressByCompetencyId(COMPETENCY_ID)).thenReturn(Set.of(USER_ID, deletedUserId));
        when(competencyProgressRepository.findByCompetencyIdAndUserId(COMPETENCY_ID, USER_ID)).thenReturn(Optional.of(progress));
        when(competencyProgressRepository.findByCompetencyIdAndUserId(COMPETENCY_ID, deletedUserId)).thenReturn(Optional.empty());

        when(competencyProgressRepository.updateProgressAndConfidence(eq(COMPETENCY_ID), eq(USER_ID), any(), any(), any(), any(), any())).thenReturn(1);

        try {
            competencyProgressService.updateProgressForUpdatedLearningObjectAsyncWithOriginalCompetencyIds(Set.of(), exercise);
        }
        finally {
            SecurityContextHolder.clearContext();
        }

        var saved = ArgumentCaptor.forClass(CompetencyProgress.class);
        verify(competencyProgressRepository).save(saved.capture());
        assertThat(saved.getValue().getUser()).isEqualTo(newParticipant);
        verify(learningPathService).updateLearningPathProgress(COURSE_ID, USER_ID);
        verify(courseCompetencyRepository).findById(COMPETENCY_ID);
        verify(competencyProgressRepository).findByCompetencyIdAndUserId(COMPETENCY_ID, USER_ID);
        verify(learningPathService, never()).updateLearningPathProgress(COURSE_ID, deletedUserId);
    }

    @Test
    void returnsTheConcurrentRefreshWithoutPropagatingStaleProgress() {
        var original = new CompetencyProgress();
        original.setProgress(20.0);
        var winner = new CompetencyProgress();
        winner.setProgress(80.0);
        when(competencyProgressRepository.findByCompetencyIdAndUserId(COMPETENCY_ID, USER_ID)).thenReturn(Optional.of(original)).thenReturn(Optional.of(winner));

        var result = competencyProgressService.updateCompetencyProgress(COMPETENCY_ID, user);

        assertThat(result).isSameAs(winner);
        assertThat(original.getProgress()).isEqualTo(20.0);
        verify(competencyProgressRepository).updateProgressAndConfidence(eq(COMPETENCY_ID), eq(USER_ID), any(), any(), any(), any(), any());
        verify(competencyProgressRepository, never()).save(any());
        verify(learningPathService, never()).updateLearningPathProgress(anyLong(), anyLong());
    }

    private void simulateConcurrentCreation() {
        when(competencyProgressRepository.findByCompetencyIdAndUserId(COMPETENCY_ID, USER_ID)).thenReturn(Optional.empty()).thenReturn(Optional.of(new CompetencyProgress()))
                .thenReturn(Optional.empty());
        // Our own INSERT loses the race with a concurrent creator -> unique-constraint violation.
        doThrow(new DataIntegrityViolationException("duplicate key value violates unique constraint \"competency_user_pkey\"")).when(competencyProgressRepository)
                .save(any(CompetencyProgress.class));
    }

    @Test
    void shouldReconcileConcurrentProgressCreationWithoutDroppingTheUpdate() {
        simulateConcurrentCreation();
        // The reconcile UPDATE finds the row the winning thread created and updates it.
        when(competencyProgressRepository.updateProgressAndConfidence(eq(COMPETENCY_ID), eq(USER_ID), any(), any(), any(), any(), any())).thenReturn(1);

        assertThatCode(() -> competencyProgressService.updateCompetencyProgress(COMPETENCY_ID, user)).doesNotThrowAnyException();

        // Non-lossy: the values from the failed INSERT attempt are re-applied via the reconcile UPDATE.
        ArgumentCaptor<CompetencyProgress> saveCaptor = ArgumentCaptor.forClass(CompetencyProgress.class);
        verify(competencyProgressRepository).save(saveCaptor.capture());
        CompetencyProgress ownAttempt = saveCaptor.getValue();

        ArgumentCaptor<Double> progressCaptor = ArgumentCaptor.forClass(Double.class);
        ArgumentCaptor<Double> confidenceCaptor = ArgumentCaptor.forClass(Double.class);
        verify(competencyProgressRepository).updateProgressAndConfidence(eq(COMPETENCY_ID), eq(USER_ID), progressCaptor.capture(), confidenceCaptor.capture(), any(), any(), any());
        assertThat(progressCaptor.getValue()).isEqualTo(ownAttempt.getProgress());
        assertThat(confidenceCaptor.getValue()).isEqualTo(ownAttempt.getConfidence());

        // The conflict path recomputes from the DB before writing (once for the initial attempt, once for the
        // reconcile), so it does not re-apply this thread's potentially-stale pre-race values.
        verify(courseCompetencyRepository, times(2)).findAllExerciseInfoByCompetencyIdAndUser(anyLong(), any(User.class));
        verify(courseCompetencyRepository, times(2)).findAllLectureUnitInfoByCompetencyIdAndUser(anyLong(), any(User.class));

        // Learning-path propagation still runs after a reconciled progress update.
        verify(learningPathService).updateLearningPathProgress(COURSE_ID, USER_ID);
    }

    @Test
    void shouldSkipPersistenceWhenTheRowVanishedDuringReconciliation() {
        simulateConcurrentCreation();
        // The row the winner created was deleted again before the reconcile UPDATE -> zero rows affected.
        when(competencyProgressRepository.updateProgressAndConfidence(eq(COMPETENCY_ID), eq(USER_ID), any(), any(), any(), any(), any())).thenReturn(0);

        CompetencyProgress result = competencyProgressService.updateCompetencyProgress(COMPETENCY_ID, user);

        // The cleanup-race path returns the in-memory computed progress (never null), so synchronous callers that
        // read getProgress()/getConfidence() do not NPE.
        assertThat(result).isNotNull();
        // No resurrection (a targeted UPDATE, not a merge/insert), and no learning-path propagation for a row that
        // no longer exists.
        verify(competencyProgressRepository).updateProgressAndConfidence(eq(COMPETENCY_ID), eq(USER_ID), any(), any(), any(), any(), any());
        verify(learningPathService, never()).updateLearningPathProgress(anyLong(), anyLong());
    }
}
